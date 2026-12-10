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
import java.util.concurrent.atomic.AtomicReference;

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

        //AtomicReference is used because the lock variables are created inside the transaction callback but needed in finally.
        AtomicReference<String> lockKeyRef = new AtomicReference<>();
        AtomicReference<String> lockTokenRef = new AtomicReference<>();
        AtomicReference<ScheduledFuture<?>> renewalRef = new AtomicReference<>();

        try {
            return transactionTemplate.execute(status -> {
                Department department = new Department();
                department.setName(departmentRequest.getName());

                departmentRepository.saveAndFlush(department);

                long id = department.getId();
                String lockKey = "lock.departments:" + id;
                String lockToken = UUID.randomUUID().toString();

                lockKeyRef.set(lockKey);
                lockTokenRef.set(lockToken);

                // Acquire the same lock used by GET, UPDATE and DELETE.
                long start = System.nanoTime();

                while (true) {
                    if (System.nanoTime() - start >= Duration.ofSeconds(5).toNanos()) {
                        throw new IllegalStateException("Timed out waiting for Redis lock.");
                    }
                    Boolean acquired;
                    try {
                        acquired = stringRedisTemplate.opsForValue()
                                .setIfAbsent(lockKey, lockToken, Duration.ofSeconds(30));
                    } catch (DataAccessException ex) {
                        throw new IllegalStateException("Cannot acquire Redis lock.", ex);
                    }

                    if (Boolean.TRUE.equals(acquired)) break;

                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Interrupted while waiting for Redis lock.", ex);
                    }
                }
                AtomicBoolean lockLost = new AtomicBoolean(false);

                renewalRef.set(redisLockTaskScheduler.scheduleAtFixedRate(() -> {
                    if (!renewLock(lockKey, lockToken)) {
                        lockLost.set(true);
                    }
                }, Duration.ofSeconds(10)));

                TransactionSynchronizationManager.registerSynchronization(
                        new TransactionSynchronization() {
                            //is more useful because it catches lock loss during the transaction.
                            @Override
                            public void beforeCommit(boolean readOnly) {
                                if (lockLost.get()) {
                                    throw new IllegalStateException(
                                            "Redis lock ownership lost. Aborting department creation.");
                                }
                            }

                            @Override
                            public void afterCommit() { //afterCommit method is only for successful commit.
                                var cache = cacheManager.getCache("department-lists");

                                var missingCache = cacheManager.getCache("missing-departments");

                                try {
                                    if (cache != null) {
                                        cache.evict("all");
                                    }
                                    if (missingCache != null) {
                                        missingCache.evict(id);
                                    }
                                }catch (DataAccessException e){
                                    log.error("Could not invalidate department caches after creation.", e);
                                }

                            }
                        });
                if (lockLost.get()) {
                    throw new IllegalStateException("Redis lock ownership lost.");
                }
                return new DepartmentResponse(
                        department.getId(),
                        department.getName()
                );

            });

        } finally {
            //stop renewal
            ScheduledFuture<?> renewalTask = renewalRef.get();

            if (renewalTask != null) {
                renewalTask.cancel(false);
            }

            String key = lockKeyRef.get();
            String token = lockTokenRef.get();

            if (key != null && token != null) {
                try {
                    stringRedisTemplate.execute(
                            RELEASE_LOCK_SCRIPT,
                            List.of(key),
                            token);
                } catch (DataAccessException ex) {
                    log.warn("Could not release Redis lock. It will expire automatically.", ex);
                }
            }
        }

    }

//Acquire Redis lock.
//Schedule lock renewal every 10 seconds.
//Check missing-departments cache.
//Check departments cache.
//If there's a cache miss, fetch from MySQL.
//Populate the cache.
//Cancel lock renewal.
//Release the Redis lock.
    public DepartmentResponse getDepartmentById(Long id) {
        Cache cache = cacheManager.getCache("departments"); //normal department cache
        Cache missingCache = cacheManager.getCache("missing-departments"); //missing-departments cache

        String lockKey = "lock.departments:" + id;
        String lockToken = UUID.randomUUID().toString(); //The unique UUID identifies the lock owner.

        long lockWaitStart = System.nanoTime();

        while (true) {
            if (System.nanoTime() - lockWaitStart >= Duration.ofSeconds(5).toNanos()) {
                throw new IllegalStateException("Timed out waiting to acquire Redis lock.");
            }

            Boolean lockAcquired;
            try {

                lockAcquired = stringRedisTemplate.opsForValue()
                        .setIfAbsent(lockKey, lockToken, Duration.ofSeconds(30)); //setIfAbsent() performs atomic lock acquisition. 30-second expiry prevents a permanently abandoned lock if an application instance crashes.
            } catch (DataAccessException ex) {
                log.warn("RedisLock unavailable. Cannot safely acquire department lock.", ex);

                throw new IllegalStateException("Cannot retrieve department while Redis locking is unavailable.", ex);
            }
            //Acquire Redis lock.
            //Start lock renewal.
            //Check the normal cache.
            //If found, return the cached response.
            //Otherwise, continue to MySQL.
            if (Boolean.TRUE.equals(lockAcquired)) {
                //the lock is still not lost
                AtomicBoolean lockLost = new AtomicBoolean(false);
                //we want to renew the lock if not done, immediately
                ScheduledFuture<?> renewalTask = null;
                try {
                    renewalTask = redisLockTaskScheduler.scheduleAtFixedRate(() -> {
                                if (!renewLock(lockKey, lockToken)) {
                                    lockLost.set(true);
                                }
                            }, Duration.ofSeconds(10)
                    );

                    //check negative caching while holding the lock
                    if (isDepartmentMissing(missingCache, id)) {
                        if (lockLost.get()) {
                            throw new IllegalStateException("redis lock lost while checking negative caching");
                        }
                        throw new DepartmentNotFoundException("department not found");
                    }

                    // Check the normal cache while holding the lock
                    DepartmentResponse cached = getCacheDepartment(cache, id);
                    //Check whether the lock was lost.
                    if (lockLost.get()) {
                        throw new IllegalStateException("Redis lock ownership lost while loading the department");
                    }
                    //lock-loss check must happen before returning a cache hit.
                    if (cached != null) {
                        return cached;
                    }

                    //cache miss: retrieve department from MySQL
                    DepartmentResponse response;
                    try {
                        response = loadDepartment(id);
                    } catch (DepartmentNotFoundException ex) {
                        if (lockLost.get()) {
                            throw new IllegalStateException(
                                    "Redis lock ownership lost while loading department");
                        }
                        //cache the missing ID only if the lock is still owned.
                        cacheMissingDepartment(missingCache, id);
                        if (lockLost.get()) {
                            throw new IllegalStateException(
                                    "Redis lock ownership lost while loading department");
                        }
                        throw ex;
                    }

                    //immediately before we populate the cache, we need to check;
                    if (lockLost.get()) {
                        throw new IllegalStateException(
                                "Redis lock ownership lost while loading department."
                        );
                    }

                    //populate the normal department cache
                    try {
                        cache.put(id, response);
                    } catch (DataAccessException ex) {
                        log.warn("could not populate department cache.", ex);
                    }

                    if (lockLost.get()) {
                        throw new IllegalStateException(
                                "Redis lock ownership lost while loading department."
                        );
                    }

                    return response;
                } finally {
                    // Stop lock renewal before releasing the lock.
                    if (renewalTask != null) {
                        renewalTask.cancel(false); //we use false; prevents future executions but lets an already-running task finish.
                    }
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

            try {
                Thread.sleep(50); //This pauses the current thread for 50 milliseconds before retrying.
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while waiting for Redis lock.", ex);
            }
        }
    }

    private DepartmentResponse loadDepartment(Long id) {
        log.info("Loading department {} from database", id);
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
            throw new IllegalStateException("Cannot safely check negative department cache.", ex);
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
            throw new IllegalStateException("could not update negative department cache", ex);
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
        if (cache == null) {
            return null;
        }
        try {
            return cache.get(id, DepartmentResponse.class);
        } catch (DataAccessException ex) {
            log.error("could not read department cache", ex);
            throw new IllegalStateException("Could not safely read department cache.", ex);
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
                //if token matches, then renew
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
                departmentRepository.flush(); // Force Hibernate to send the UPDATE to MySQL but not committed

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
                    throw new IllegalStateException(
                            "Redis lock ownership lost. Aborting department update.");
                }

                return new DepartmentResponse(
                        department.getId(),
                        department.getName()
                );
            });
        } finally {   //for clean up
            if (renewalTask != null) {
                renewalTask.cancel(false);
            }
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

    public void deleteDepartment(Long id) {

        String lockKey = "lock.departments:" + id;
        String lockToken = UUID.randomUUID().toString();

        long lockWaitStart = System.nanoTime();

        while (true) {
            if (System.nanoTime() - lockWaitStart >= Duration.ofSeconds(5).toNanos()) {
                throw new IllegalStateException("Timed out waiting to acquire Redis lock.");
            }

            Boolean acquired;
            try {
                acquired = stringRedisTemplate.opsForValue()
                        .setIfAbsent(lockKey, lockToken, Duration.ofSeconds(30));
            } catch (DataAccessException ex) {
                throw new IllegalStateException("Cannot acquire Redis lock for department deletion.", ex);
            }

            if (Boolean.TRUE.equals(acquired)) {
                break;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for Redis lock.", ex);
            }
        }

        AtomicBoolean lockLost = new AtomicBoolean(false);
        ScheduledFuture<?> renewalTask = null;

        try {
            renewalTask = redisLockTaskScheduler.scheduleAtFixedRate(() -> {
                if (!renewLock(lockKey, lockToken)) {
                    lockLost.set(true);
                }
            }, Duration.ofSeconds(10));
            transactionTemplate.execute(status -> {

                if (lockLost.get()) {
                    throw new IllegalStateException("Redis lock ownership lost.");
                }

                Department department = departmentRepository.findById(id)
                        .orElseThrow(() -> new DepartmentNotFoundException("department not found"));

                if (!department.getEmployees().isEmpty()) {
                    throw new DepartmentHasEmployeesException(
                            "Cannot delete department because it has employees");
                }

                departmentRepository.delete(department);
                departmentRepository.flush();

                if (lockLost.get()) {
                    throw new IllegalStateException("Redis lock ownership lost. Aborting deletion.");
                }

                TransactionSynchronizationManager.registerSynchronization(
                        new TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                var cache = cacheManager.getCache("departments");
                                var listCache = cacheManager.getCache("department-lists");

                                if (cache != null) cache.evict(id);
                                if (listCache != null) listCache.evict("all");
                            }
                        });

                return null;
            });
        } finally {
            if (renewalTask != null) {
                renewalTask.cancel(false);
            }
            try {
                stringRedisTemplate.execute(RELEASE_LOCK_SCRIPT, List.of(lockKey), lockToken);
            } catch (DataAccessException ex) {
                log.warn("Could not release Redis lock. It will expire automatically.", ex);
            }
        }
    }
}


