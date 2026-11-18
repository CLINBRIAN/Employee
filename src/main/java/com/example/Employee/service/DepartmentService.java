package com.example.Employee.service;

import com.example.Employee.dto.DepartmentRequest;
import com.example.Employee.dto.DepartmentResponse;

import com.example.Employee.exception.DepartmentHasEmployeesException;
import com.example.Employee.exception.DepartmentNotFoundException;
import com.example.Employee.model.Department;
import com.example.Employee.repository.DepartmentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;

import org.springframework.cache.annotation.Cacheable;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
@RequiredArgsConstructor
@Slf4j
public class DepartmentService {
    private final DepartmentRepository departmentRepository;
    private final CacheManager cacheManager;
    private final StringRedisTemplate stringRedisTemplate;
    private final TaskScheduler redisLockTaskScheduler;
    private final TransactionTemplate transactionTemplate;

    @Transactional
    public DepartmentResponse createDepartment(DepartmentRequest departmentRequest) {
        Department department = new Department();
        department.setName(departmentRequest.getName());

        departmentRepository.save(department);

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() { //afterCommit method is only for successful commit.
                        var cache = cacheManager.getCache("department-lists");

                        var missingCache = cacheManager.getCache("missing-departments");

                        if (cache != null) {
                            cache.evict("all");
                        }
                        if (missingCache != null) {
                            try {
                                missingCache.evict(department.getId());
                            } catch (
                                    DataAccessException ex) { //if cache not available, we catch DataAccessException exception
                                log.warn("could not evict negative department cache", ex);
                            }
                        }
                    }
                });

        return new DepartmentResponse(
                department.getId(),
                department.getName()
        );
    }

    /// /The distributed locking flow
    /// 1. Check Redis cache first.
    /// 2. If there's a miss, try acquiring the department-specific Redis lock.
    /// 3. Only the request that acquires the lock can load from MySQL.
    /// 4. Other requests wait and repeatedly check Redis.
    /// 5. The lock owner populates Redis and releases the lock.
    public DepartmentResponse getDepartmentById(Long id) {
        Cache cache = cacheManager.getCache("departments"); //normal department cache

        if (cache == null) {
            return loadDepartment(id);
        }

        DepartmentResponse cached = getCacheDepartment(cache, id);
        if (cached != null) {
            return cached;
        }
//Check the normal departments cache.
//Check missing-departments.
//If the ID is recorded as missing, throw DepartmentNotFoundException without querying MySQL.
// Otherwise, continue with your existing distributed-lock logic.
//If MySQL confirms the department doesn't exist, store a negative-cache entry for 30 seconds.
        Cache missingCache = cacheManager.getCache("missing-departments"); //missing-departments cache

        if (isDepartmentMissing(missingCache, id)) {
            throw new DepartmentNotFoundException("department not found");
        }
        String lockKey = "lock.departments:" + id;
        String lockToken = UUID.randomUUID().toString(); //The unique UUID identifies the lock owner.

        while (true) {
            Boolean lockAcquired;

            try {
                lockAcquired = stringRedisTemplate.opsForValue()
                        .setIfAbsent(lockKey, lockToken, Duration.ofSeconds(30)); //setIfAbsent() performs atomic lock acquisition. 30-second expiry prevents a permanently abandoned lock if an application instance crashes.
            } catch (DataAccessException ex) {
                log.warn("RedisLock unavailable. Falling back to database", ex);

                try {
                    return loadDepartment(id);
                } catch (DepartmentNotFoundException notFound) {
                    cacheMissingDepartment(missingCache, id);
                    throw notFound;
                }
            }
            if (Boolean.TRUE.equals(lockAcquired)) {
                //we want to renew the lock if not done, immediately
                ScheduledFuture<?> renewalTask = redisLockTaskScheduler.scheduleAtFixedRate(() ->
                        renewLock(lockKey, lockToken), Duration.ofSeconds(10)
                );
                try {
                    //check cache again after acquiring the lock
                    cached = getCacheDepartment(cache, id);

                    if (cached != null) {
                        return cached;
                    }
                    if (isDepartmentMissing(missingCache, id)) {
                        throw new DepartmentNotFoundException("department not found");
                    }
                    //only lock the owner loads from MYSQL
                    // DepartmentResponse response = loadDepartment(id);
                    //This is where the pieces come together:
                    //The request misses the normal department cache.It misses the negative cache.It acquires the distributed lock.It checks both caches again.
                    //It calls loadDepartment(id).MySQL confirms the department doesn't exist.DepartmentNotFoundException is thrown.We catch that exception and store true in the negative cache.
                    //We rethrow the exception so the client still receives 404.
                    DepartmentResponse response;
                    try {
                        response = loadDepartment(id);
                        ///this is where I included my sleep method for testing cache concurrency problem
                    } catch (DepartmentNotFoundException ex) {
                        cacheMissingDepartment(missingCache, id);
                        throw ex;
                    }

                    try {
                        cache.put(id, response);
                    } catch (DataAccessException ex) {
                        log.warn("could not populate department cache.", ex);
                    }

                    return response;
                } finally {
                    //renewal task is cancelled when the lock owner finishes, before releasing the Redis lock.
                    renewalTask.cancel(false);
                    //release only if this request still owns the lock
                    try {
                        stringRedisTemplate.execute(
                                RELEASE_LOCK_SCRIPT,
                                List.of(lockKey),
                                lockToken
                        );
                    } catch (DataAccessException ex) {
                        log.warn("could not release Redis lock. it will expire automatically.", ex);
                    }
                }
            }
            //The second cache check prevents unnecessary database queries after waiting.
            //another request owns the lock. check whether it populated the cache.
            // cached = getCacheDepartment(cache, id);

            if (isDepartmentMissing(missingCache, id)) {
                throw new DepartmentNotFoundException("department not found");
            }
            try {
                Thread.sleep(50); //This pauses the current thread for 50 milliseconds before retrying.
            } catch (Exception ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while waiting for Redis lock.", ex);
            }
        }
    }

    private DepartmentResponse loadDepartment(Long id) {
        log.info("Loading department {} from database", id);
        ////for testing reasons
//        try {
//            Thread.sleep(45_000);
//        }catch (InterruptedException ex){
//            Thread.currentThread().interrupt();
//            throw new RuntimeException(ex);
//        }
        Department department = departmentRepository.findById(id).orElse(null);

        if (department == null) {
            throw new DepartmentNotFoundException("department not found");
        }


        return new DepartmentResponse(
                department.getId(),
                department.getName()
        );
    }

    //These 2 methods: ensure that a Redis failure doesn't prevent the application from falling back to MySQL.
    private boolean isDepartmentMissing(Cache cache, Long id) {
        if (cache == null) {  //If Spring cannot provide the missing-departments cache, we cannot use negative caching.continue with the normal database-loading process.
            return false;
        }
        try {
            return Boolean.TRUE.equals(cache.get(id, Boolean.class)); //Retrieve the cached value. This asks Redis for the entry associated with the department ID and expects a Boolean value.
        } catch (
                DataAccessException ex) { //If Redis fails, we don't want the application to become unavailable.We log the failure and allow the application to fall back to MySQL.
            log.warn("could not read negative department cache. ", ex);
            return false;
        }
    }

    //Storing a missing department
    private void cacheMissingDepartment(Cache cache, Long id) {
        if (cache == null) {
            return;
        }
        try {
            cache.put(id, true);
        } catch (DataAccessException ex) {
            log.warn("could not store negative department cache. ", ex);
        }
    }

    //THIS IS REDIS LUA script.
    private static final DefaultRedisScript<Long> RELEASE_LOCK_SCRIPT =
            new DefaultRedisScript<>(
                    "if redis.call('get', KEYS[1]) == ARGV[1]" + //Read the current lock token. Compare it with the token supplied by the request.
                            "then return redis.call('del', KEYS[1])" + //Delete the lock only if the tokens match.
                            "else return 0 end ", //Otherwise, leave the lock untouched.
                    Long.class
            );
    //RENEWAL script
    private static final DefaultRedisScript<Long> RENEWAL_LOCK_SCRIPT =
            new DefaultRedisScript<>(
                    "if redis.call('get', KEYS[1]) == ARGV[1] then " +   //Reads the lock stored in Redis.Checks whether its token matches the requesting thread's token.
                            "return redis.call('expire', KEYS[1], ARGV[2]) " +  //If it matches, extends the lock by the supplied number of seconds
                            "else return 0 end", //f it doesn't match, returns 0 and leaves the lock untouched.
                    Long.class  //means Long returns 1 lock is renewed and 0 if lock does not exist
            );

    //renewal lock
    private boolean renewLock(String lockKey, String lockToken) {
        try {
            Long result = stringRedisTemplate.execute(
                    RENEWAL_LOCK_SCRIPT,
                    List.of(lockKey),
                    lockToken,
                    "30"    //how long the lock remains valid after each successful renewal.
            );
            return Long.valueOf(1L).equals(result); //means we return 1 → true (renewal succeeded).0 → false (lock ownership was lost). null → false (no confirmation).

        } catch (DataAccessException ex) {  //if redis is unavailable,
            log.warn("could not renew RedisLock: {}", lockKey, ex);
            return false; //This means we treat an unsuccessful renewal and an unconfirmed renewal as unsafe.
        }
    }

    private DepartmentResponse getCacheDepartment(Cache cache, Long id) {
        try {
            return cache.get(id, DepartmentResponse.class);
        } catch (DataAccessException ex) {
            return null;
        }
    }

    @Transactional(readOnly = true)
    @Cacheable(value = "department-lists", key = "'all'")
    public List<DepartmentResponse> getAllDepartments() {
        List<Department> departments = departmentRepository.findAll();

        return departments.stream()
                .map(department -> new DepartmentResponse(
                        department.getId(),
                        department.getName()
                )).toList();
    }

    public DepartmentResponse updateDepartment(Long id, DepartmentRequest request) {

        String lockKey = "lock.departments:" + id;
        String lockToken = UUID.randomUUID().toString();

        //Attempts to acquire the Redis lock.If successful, break exits the loop. If unsuccessful, waits 50 milliseconds. Retries until successful.
        //If Redis is unavailable, throws an exception instead of updating without the lock.
        long lockWaitStart = System.nanoTime(); //This records when the request started waiting for the Redis lock.
        while (true) {

            Boolean acquired;
            try {
                //This checks whether the request has already spent 5 seconds waiting
                if (System.nanoTime() - lockWaitStart >= Duration.ofSeconds(5).toNanos()) {
                    throw new IllegalStateException("Timed out waiting to acquire Redis lock. ");
                }
                //acquire redis lock. We need PUT to acquire the Redis lock before touching MySQL.
                acquired = stringRedisTemplate.opsForValue()
                        .setIfAbsent(lockKey, lockToken, Duration.ofSeconds(30));

            } catch (DataAccessException ex) {
                throw new IllegalStateException("cannot acquire Redis lock for department update", ex);
            }

            if (Boolean.TRUE.equals(acquired)) {
                break;
            }

            try {
                Thread.sleep(50);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for Redis lock", ex);
            }

        }
        //false here means we have not lost the lock
        AtomicBoolean lockLost = new AtomicBoolean(false);
        //now that we have acquired the lock, after break exiting the loop
        //We now need to start the renewal task after PUT successfully acquires the lock.
        ScheduledFuture<?> renewalTask = null;

        try {

            renewalTask = redisLockTaskScheduler.scheduleAtFixedRate(() -> {
                if (!renewLock(lockKey, lockToken)) {
                    lockLost.set(true);           //true here means we have lost the lock
                }
            }, Duration.ofSeconds(10));
            //database Transaction will go here
            return transactionTemplate.execute(status -> {
                //if the renewal fails and the lock is lost. everything too falls apart and the db rolls back.
                if (lockLost.get()) {
                    throw new IllegalStateException("Redis lock ownership lost. Aborting department update.");
                }
                //db update logic goes here
                Department department = departmentRepository.findById(id).orElseThrow(() ->
                        new DepartmentNotFoundException("department not found"));

                department.setName(request.getName()); //saved through dirty checking
                //Register the after-commit callback, this is for cache evict
                TransactionSynchronizationManager.registerSynchronization(
                        new TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                var cache = cacheManager.getCache("departments");
                                var listCache = cacheManager.getCache("department-lists");

                                if (cache != null) {
                                    cache.evict(id);
                                }
                                if (listCache != null) {
                                    listCache.evict("all");
                                }
                            }
                        }
                );
                if (lockLost.get()) {
                    throw new IllegalStateException("Redis lock ownership lost. Aborting department update.");
                }
                return new DepartmentResponse(
                        department.getId(),
                        department.getName()
                );
            });
        } finally {   //for clean up
            renewalTask.cancel(false);
            //release Redis lock will go here
            try {
                stringRedisTemplate.execute(
                        RELEASE_LOCK_SCRIPT,
                        List.of(lockKey),
                        lockToken
                );
            } catch (DataAccessException ex) {
                log.warn("could not release Redis lock. it will expire automatically.", ex);
            }
        }
    }

    @Transactional
    public void deleteDepartment(Long id) {
        Department department = departmentRepository.findById(id).orElseThrow(() ->
                new DepartmentNotFoundException("department not found"));

        if (!department.getEmployees().isEmpty()) {
            throw new DepartmentHasEmployeesException("Cannot delete department because it has employees");
        }
        departmentRepository.delete(department);

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                var cache = cacheManager.getCache("departments");
                var listCache = cacheManager.getCache("department-lists");

                if (cache != null) {
                    cache.evict(id);
                }
                if (listCache != null) {
                    listCache.evict("all");
                }
            }
        });
    }


}
