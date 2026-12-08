package com.example.Employee;

import com.example.Employee.dto.DepartmentRequest;
import com.example.Employee.dto.DepartmentResponse;
import com.example.Employee.exception.DepartmentHasEmployeesException;
import com.example.Employee.exception.DepartmentNotFoundException;
import com.example.Employee.model.Department;
import com.example.Employee.model.Employee;
import com.example.Employee.repository.DepartmentRepository;
import com.example.Employee.service.DepartmentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class DepartmentServiceTest {
    @Mock
    private DepartmentRepository departmentRepository;
    @Mock
    private CacheManager cacheManager;
    @Mock
    private StringRedisTemplate stringRedisTemplate;
    @Mock
    private TaskScheduler redisLockTaskScheduler;
    @Mock
    private TransactionTemplate transactionTemplate;
    @InjectMocks
    private DepartmentService departmentService;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private Cache departmentCache;
    @Mock
    private Cache listCache;
    @Mock
    private Cache cacheMissing;
    @Mock
    private ScheduledFuture<?> renewalFuture;

    /// /cache hit test
//    The cached department is returned.
//    MySQL is not queried.
//    The Redis lock is acquired.
//    Lock renewal is scheduled and then cancelled when the method finishes.
    @Test
    void shouldReturnCachedDepartmentWithoutQueryingDatabase() {
        //arrange
        Long departmentId = 1L;

        DepartmentResponse cachedResponse = mock(DepartmentResponse.class);
        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);

        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                eq(Duration.ofSeconds(30))
        )).thenReturn(true);

        //cache lookup
        when(cacheManager.getCache("departments"))
                .thenReturn(departmentCache);
        when(cacheManager.getCache("missing-departments"))
                .thenReturn(cacheMissing);

        when(cacheMissing.get(departmentId, Boolean.class))
                .thenReturn(null);
        when(departmentCache.get(departmentId, DepartmentResponse.class))
                .thenReturn(cachedResponse);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        any(Runnable.class),
                        eq(Duration.ofSeconds(10))
                );

        //act
        DepartmentResponse result = departmentService.getDepartmentById(departmentId);

        //assert
        assertSame(cachedResponse, result);

        //verify
        verify(departmentRepository, never()).findById(departmentId);
        verify(valueOperations).setIfAbsent(
                anyString(),
                anyString(),
                eq(Duration.ofSeconds(30))
        );
        verify(redisLockTaskScheduler).scheduleAtFixedRate(
                any(Runnable.class),
                eq(Duration.ofSeconds(10))
        );
        verify(renewalFuture).cancel(false);
    }

    /// /cache miss
    @Test
    void shouldFetchDepartmentFromDatabaseWhenCacheMisses() {
        Long departmentId = 1L;
        Department department = new Department();
        department.setId(departmentId);
        department.setName("Engineering");

        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(), any(Duration.class)
        )).thenReturn(true);
        //stub the cache manager to return the cache
        when(cacheManager.getCache("missing-departments"))
                .thenReturn(cacheMissing);
        when(cacheManager.getCache("departments"))
                .thenReturn(departmentCache);
        when(departmentRepository.findById(departmentId))
                .thenReturn(Optional.of(department));
        //the cache returns null
        when(departmentCache.get(departmentId, DepartmentResponse.class))
                .thenReturn(null);
        when(cacheMissing.get(departmentId, Boolean.class))
                .thenReturn(null);


        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        any(Runnable.class),
                        any(Duration.class)
                );

        //act
        DepartmentResponse response = departmentService.getDepartmentById(departmentId);

        //assert
        assertNotNull(response);
        assertEquals(departmentId, response.getId());
        assertEquals("Engineering", response.getName());

        //verify
        verify(departmentCache).get(departmentId, DepartmentResponse.class);
        verify(departmentRepository).findById(departmentId);
        verify(departmentCache).put(eq(departmentId), any(DepartmentResponse.class));
        verify(renewalFuture).cancel(false);
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                eq(List.of("lock.departments:1")),
                anyString()
        );

    }


    //    Retrieval	Department not found / exception handling
    @Test
    void shouldReturnExceptionWhenDatabaseMissesDepartment() {

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class))
        ).thenReturn(true);

        when(departmentRepository.findById(99L))
                .thenReturn(Optional.empty());

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler)
                .scheduleAtFixedRate(any(Runnable.class), any(Duration.class));

        //act and assert
        assertThrows(DepartmentNotFoundException.class, () ->
                departmentService.getDepartmentById(99L));

        //verify
        verify(departmentRepository).findById(99L);
        verify(departmentCache, never()).put(any(), any());
        verify(renewalFuture).cancel(false); //the renewal is cancelled

        //verifies that release lock was called
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                eq(List.of("lock.departments:99")),
                anyString()
        );
    }

    @Test
    void shouldThrowDepartmentNotFoundExceptionWhenDatabaseReturnsEmpty() {
        when(cacheManager.getCache("missing-departments"))
                .thenReturn(cacheMissing);
        when(cacheManager.getCache("departments"))
                .thenReturn(departmentCache);

        //both cache look up is empty
        when(cacheMissing.get(99L, Boolean.class))
                .thenReturn(null);
        when(departmentCache.get(99L, DepartmentResponse.class))
                .thenReturn(null);

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        any(Runnable.class),
                        any(Duration.class)
                );
        when(departmentRepository.findById(99L))
                .thenReturn(Optional.empty());

        assertThrows(DepartmentNotFoundException.class, () ->
                departmentService.getDepartmentById(99L));

        verify(departmentRepository).findById(99L);
        verify(cacheMissing).put(99L, true);
        verify(departmentCache, never()).put(eq(99L), any(DepartmentResponse.class));
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);


    }

    //tries to acquire the lock but the lock is never released
    @Test
    void shouldThrowExceptionWhenRedisLockAcquisitionTimesOutInGet() {
        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                any(),
                any(),
                any(Duration.class)
        )).thenReturn(false);

        //assert
        IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
                departmentService.getDepartmentById(1L));

        assertEquals("Timed out waiting to acquire Redis lock.", exception.getMessage());

        //verify
        verify(valueOperations, atLeast(2))
                .setIfAbsent(
                        anyString(),
                        anyString(),
                        any(Duration.class));

        verify(departmentRepository, never()).findById(1L);


    }

    //what happens when redis throws a dataAccessexception during lock acquisition
    @Test
    void shouldThrowExceptionWhenRedisFailsDuringLockAcquisition() {
        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                any(),
                any(),
                any(Duration.class)
        )).thenThrow(new DataAccessException("Redis unavailable") {
        });

        //assert and act
        IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
                departmentService.getDepartmentById(1L));

        assertEquals("Cannot retrieve department while Redis locking is unavailable.", exception.getMessage());

        //verify
        verify(departmentRepository, never()).findById(1L);
        verify(stringRedisTemplate, never()).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture, never()).cancel(true);
        verify(redisLockTaskScheduler, never())
                .scheduleAtFixedRate(any(Runnable.class), any(Duration.class));
    }

    @Test
    void shouldThrowExceptionWhenDepartmentCacheReadFails() {

        when(cacheManager.getCache("departments"))
                .thenReturn(departmentCache);
        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler)
                .scheduleAtFixedRate(any(Runnable.class), any(Duration.class));

        when(departmentCache.get(1L, DepartmentResponse.class))
                .thenThrow(new DataAccessException("Redis unavailable") {
                });

        //assert
        IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
                departmentService.getDepartmentById(1L));

        assertEquals("Could not safely read department cache.", exception.getMessage());

        //verify
        verify(departmentRepository, never()).findById(1L);
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }

    /// /test database failure after a successful cache miss.
    @Test
    void shouldPropagateExceptionWhenDatabaseFailsAfterCacheMiss() {
        when(cacheManager.getCache("departments"))
                .thenReturn(departmentCache);
        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler)
                .scheduleAtFixedRate(any(Runnable.class), any(Duration.class));

        when(departmentCache.get(1L, DepartmentResponse.class))
                .thenReturn(null);

        when(departmentRepository.findById(1L))
                .thenThrow(new DataAccessException("database unavailable") {
                });
        // assert
        DataAccessException exception = assertThrows(DataAccessException.class, () ->
                departmentService.getDepartmentById(1L));
        //verify
        verify(departmentRepository).findById(1L);
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }

    //    Negative caching.	Missing department is cached
    @Test
    void shouldCacheMissingDepartmentAfterDatabaseMiss() {
        when(cacheManager.getCache("missing-departments"))
                .thenReturn(cacheMissing);
        when(cacheManager.getCache("departments"))
                .thenReturn(departmentCache);
        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);
        doReturn(renewalFuture)
                .when(redisLockTaskScheduler)
                .scheduleAtFixedRate(any(Runnable.class), any(Duration.class));

        when(departmentCache.get(1L, DepartmentResponse.class))
                .thenReturn(null);
        when(departmentRepository.findById(1L))
                .thenReturn(Optional.empty());
        //assert
        assertThrows(DepartmentNotFoundException.class, () ->
                departmentService.getDepartmentById(1L));


        //verify
        verify(departmentCache).get(1L, DepartmentResponse.class);
        verify(cacheMissing).put(1L, true);
        verify(departmentRepository).findById(1L);
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }

    /// /negative cache hit
    @Test
    void shouldCacheMissingDepartment() {
        when(cacheManager.getCache("missing-departments"))
                .thenReturn(cacheMissing);
        when(cacheManager.getCache("departments"))
                .thenReturn(departmentCache);

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);
        doReturn(renewalFuture)
                .when(redisLockTaskScheduler)
                .scheduleAtFixedRate(any(Runnable.class), any(Duration.class));

        when(cacheMissing.get(1L, Boolean.class))
                .thenReturn(true);

        assertThrows(DepartmentNotFoundException.class, () ->
                departmentService.getDepartmentById(1L));

        //verify
        verify(departmentRepository, never()).findById(1L);
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);


    }

    @Test
    void shouldAcquireLockAfterRetries() {
        Department department = new Department();
        department.setName("HR");
        department.setId(99L);

        when(cacheManager.getCache("missing-departments"))
                .thenReturn(cacheMissing);
        when(cacheManager.getCache("departments"))
                .thenReturn(departmentCache);

        //both cache misses
        when(cacheMissing.get(99L, Boolean.class))
                .thenReturn(null);
        when(departmentCache.get(99L, DepartmentResponse.class))
                .thenReturn(null);

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(false, false, true);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        any(Runnable.class),
                        any(Duration.class)
                );
        when(departmentRepository.findById(99L))
                .thenReturn(Optional.of(department));

        DepartmentResponse response = departmentService.getDepartmentById(99L);

        assertEquals(99L, response.getId());

        verify(departmentRepository).findById(99L);
        verify(valueOperations, times(3)).setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        );
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }

    //    Creation: Successful creation and cache eviction
    @Test
    void shouldCreateDepartmentSuccessfully() {
        DepartmentRequest request = new DepartmentRequest();
        request.setName("TECH");

        when(cacheManager.getCache("department-lists"))
                .thenReturn(listCache);
        when(cacheManager.getCache("missing-departments"))
                .thenReturn(cacheMissing);

        doAnswer(invocationOnMock -> {
            Department saved = invocationOnMock.getArgument(0);
            saved.setId(99L);
            return saved;
        }).when(departmentRepository).saveAndFlush(any(Department.class));

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);
        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        any(Runnable.class),
                        any(Duration.class)
                );
        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        TransactionSynchronizationManager.initSynchronization();
        try {
            DepartmentResponse response = departmentService.createDepartment(request);

            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

            assertEquals("TECH", response.getName());

            assertEquals(99L, response.getId());

            verify(departmentRepository).saveAndFlush(argThat(d -> d.getName().equals("TECH")));
            verify(listCache).evict("all");
            verify(cacheMissing).evict(99L);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }

    @Test
    void shouldThrowExceptionDuringDatabaseException() {

        DepartmentRequest request = new DepartmentRequest();
        request.setName("TECH");


        doThrow(new RuntimeException("database failure"))
                .when(departmentRepository)
                .saveAndFlush(any(Department.class));

        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        assertThrows(RuntimeException.class, () ->
                departmentService.createDepartment(request));

        verify(departmentRepository).saveAndFlush(any(Department.class));
        verify(stringRedisTemplate, never()).opsForValue();
        verify(valueOperations, never()).setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        );
        verify(cacheManager, never()).getCache(anyString());
        verify(redisLockTaskScheduler, never()).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );
        verify(renewalFuture, never()).cancel(false);

    }

    @Test
    void shouldThrowExceptionWhenRedisLockAcquisitionTimesOutInCreate() {
        DepartmentRequest request = new DepartmentRequest();
        request.setName("TECH");

        doAnswer(invocationOnMock -> {
            Department department = invocationOnMock.getArgument(0);
            department.setId(99L);
            return department;
        }).when(departmentRepository).saveAndFlush(any(Department.class));

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(false);

        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        assertThrows(IllegalStateException.class, () ->
                departmentService.createDepartment(request));

        verify(departmentRepository).saveAndFlush(any(Department.class));
        verify(valueOperations, atLeast(2)).setIfAbsent(
                anyString(), anyString(), any(Duration.class)
        );
        verify(redisLockTaskScheduler, never()).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture, never()).cancel(false);
    }

    @Test
    void shouldThrowExceptionWhenFailsToAcquireLock() {
        DepartmentRequest request = new DepartmentRequest();
        request.setName("TECH");

        doAnswer(invocationOnMock -> {
            Department department = invocationOnMock.getArgument(0);
            department.setId(99L);
            return department;
        }).when(departmentRepository).saveAndFlush(any(Department.class));

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        doThrow(new DataAccessException("Redis unavailable") {
        })
                .when(valueOperations).setIfAbsent(anyString(), anyString(), any(Duration.class));
        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        assertThrows(IllegalStateException.class, () ->
                departmentService.createDepartment(request));

        verify(departmentRepository).saveAndFlush(any(Department.class));
        verify(valueOperations).setIfAbsent(
                anyString(), anyString(), any(Duration.class));
        verify(redisLockTaskScheduler, never()).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );
        verify(stringRedisTemplate).execute(
                any(RedisScript.class), anyList(), anyString()
        );
        verify(renewalFuture, never()).cancel(false);
    }

    @Test
    void shouldThrowExceptionWhenLockIsLostImmediatelyAfterAcquisition() {
        DepartmentRequest request = new DepartmentRequest();
        request.setName("TECH");

        //save succeeds
        doAnswer(invocationOnMock -> {
            Department saved = invocationOnMock.getArgument(0);
            saved.setId(99L);
            return saved;
        }).when(departmentRepository).saveAndFlush(any(Department.class));

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                anyList(),
                anyString(),
                any()
        )).thenReturn(0L);

        doAnswer(invocationOnMock -> {
            Runnable testRenewal = invocationOnMock.getArgument(0);
            testRenewal.run();
            return renewalFuture;
        }).when(redisLockTaskScheduler).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );

        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        assertThrows(IllegalStateException.class, () ->
                departmentService.createDepartment(request));

        verify(departmentRepository).saveAndFlush(any(Department.class));
        verify(valueOperations).setIfAbsent(
                anyString(), anyString(), any(Duration.class)
        );
        verify(redisLockTaskScheduler).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );
        verify(cacheManager, never()).getCache(any());
        verify(stringRedisTemplate).execute(
                any(RedisScript.class), anyList(), anyString()
        );
        verify(renewalFuture).cancel(false);

    }

    @Test
    void shouldAbortCreationWhenLockIsLostBeforeCommit() {
        DepartmentRequest request = new DepartmentRequest();
        request.setName("TECH");

        //save succeeds
        doAnswer(invocationOnMock -> {
            Department saved = invocationOnMock.getArgument(0);
            saved.setId(99L);
            return saved;
        }).when(departmentRepository).saveAndFlush(any(Department.class));

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);

        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                anyList(),
                anyString(),
                any()
        )).thenReturn(0L);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        captor.capture(),
                        any(Duration.class)
                );

        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            Object result = callback.doInTransaction(mock(TransactionStatus.class));

            captor.getValue().run();

            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.beforeCommit(false));

            return result;
        }).when(transactionTemplate).execute(any());

        TransactionSynchronizationManager.initSynchronization();
        try {
            IllegalStateException response = assertThrows(IllegalStateException.class, () ->
                    departmentService.createDepartment(request));

            assertEquals("Redis lock ownership lost. Aborting department creation.", response.getMessage());
            verify(departmentRepository).saveAndFlush(any(Department.class));
            verify(transactionTemplate).execute(any());

        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        verify(redisLockTaskScheduler).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );
        verify(valueOperations).setIfAbsent(anyString(), anyString(), any(Duration.class));
        verify(cacheManager, never()).getCache(any());
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }


    //    Update: Successful update and cache invalidation
    @Test
    void shouldUpdateDepartmentAndInvalidateCachesSuccessfully() {
        DepartmentRequest request = new DepartmentRequest();
        request.setName("HR");

        Department department = new Department();
        department.setId(99L);
        department.setName("IT");

        when(cacheManager.getCache("departments"))
                .thenReturn(departmentCache);
        when(cacheManager.getCache("department-lists"))
                .thenReturn(listCache);

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        any(Runnable.class),
                        any(Duration.class)
                );
        when(departmentRepository.findById(99L))
                .thenReturn(Optional.of(department));
        //transaction callback
        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());


        TransactionSynchronizationManager.initSynchronization();
        try {
            DepartmentResponse response = departmentService.updateDepartment(99L, request);

            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            assertEquals(99L, response.getId());

            verify(departmentRepository).flush();
            verify(departmentCache).evict(99L);
            verify(listCache).evict("all");

        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);
    }

    @Test
    void shouldThrowExceptionWhenAcquireLockAndDatabaseIsEmptyUpdate() {
        DepartmentRequest request = new DepartmentRequest();
        request.setName("HR");

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        any(Runnable.class),
                        any(Duration.class)
                );

        when(departmentRepository.findById(99L))
                .thenReturn(Optional.empty());

        doAnswer(invocation -> {
            TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class)
            );
        }).when(transactionTemplate).execute(any());

        assertThrows(DepartmentNotFoundException.class, () ->
                departmentService.updateDepartment(99L, request));

        // assertEquals("department not found", exception.getMessage());
        verify(departmentRepository, never()).flush();
        verify(departmentRepository).findById(99L);
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }

    //update times out acquiring redis lock
    @Test
    void shouldThrowExceptionWhenUpdateLockAcquisitionTimesOut() {
        DepartmentRequest request = new DepartmentRequest();
        request.setName("HR");

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                any(),
                any(),
                any(Duration.class)
        )).thenReturn(false);

        IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
                departmentService.updateDepartment(1L, request));

        assertEquals("Timed out waiting to acquire Redis lock. ", exception.getMessage());
        //verify
        verify(departmentRepository, never()).findById(1L);
        verify(departmentRepository, never()).flush();
        verify(redisLockTaskScheduler, never()).scheduleAtFixedRate(
                any(Runnable.class), any(Duration.class));

    }

    @Test
    void shouldNotEvictCachesWhenUpdateTransactionFails() {
        DepartmentRequest request = new DepartmentRequest();
        request.setName("HR");

        Department department = new Department();
        department.setId(99L);
        department.setName("IT");

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        any(Runnable.class),
                        any(Duration.class)
                );

        when(departmentRepository.findById(99L))
                .thenReturn(Optional.of(department));
        doThrow(new IllegalStateException("Database flush failed"))
                .when(departmentRepository).flush();

        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        TransactionSynchronizationManager.initSynchronization();
        try {
            assertThrows(IllegalStateException.class, () ->
                    departmentService.updateDepartment(99L, request));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        verify(departmentRepository).flush();
        verify(departmentRepository).findById(99L);
        verify(departmentCache, never()).evict(99L);
        verify(listCache, never()).evict("all");
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);
    }

    @Test
    void shouldAbortUpdateWhenRedisLockIsLostAfterFlush() {
        DepartmentRequest request = new DepartmentRequest();
        request.setName("HR");

        Department department = new Department();
        department.setId(99L);
        department.setName("IT");

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        //service schedules, the renewal of the task after acquiring the lock
        //then,
        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);

        //then captor captures the runnable task:: improved version of renewal redis lock
        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        runnableCaptor.capture(), //here
                        any(Duration.class)
                );
        //mock a failed renewal, meaning we have lost the lock since we return 0L
        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                anyList(),
                anyString(),
                any()
        )).thenReturn(0L);

        when(departmentRepository.findById(99L))
                .thenReturn(Optional.of(department));

        //we need now to call locklost
        doAnswer(invocationOnMock -> {
            Runnable renewTask = runnableCaptor.getValue(); //the runnable, captured task is executed here
            renewTask.run();
            return null;
        }).when(departmentRepository).flush();

        //then  the transaction callback
        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        TransactionSynchronizationManager.initSynchronization();
        try {

            assertThrows(IllegalStateException.class, () ->
                    departmentService.updateDepartment(99L, request));

            verify(departmentCache, never()).evict(99L);
            verify(listCache, never()).evict("all");
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        //verify
        verify(departmentRepository).findById(99L);
        verify(departmentRepository).flush();
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(redisLockTaskScheduler).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );
        verify(renewalFuture).cancel(false);


    }

    //deletion success
    @Test
    void shouldDeleteDepartmentSuccessfully() {
        Department department = new Department();
        department.setName("HR");
        department.setId(99L);
        department.setEmployees(new ArrayList<>());

        when(cacheManager.getCache("departments"))
                .thenReturn(departmentCache);
        when(cacheManager.getCache("department-lists"))
                .thenReturn(listCache);

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        any(Runnable.class),
                        any(Duration.class)
                );
        when(departmentRepository.findById(99L))
                .thenReturn(Optional.of(department));

        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        TransactionSynchronizationManager.initSynchronization();
        try {
            departmentService.deleteDepartment(99L);

            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

            verify(departmentRepository).findById(99L);
            verify(departmentRepository).flush();
            verify(departmentCache).evict(99L);
            verify(listCache).evict("all");
            verify(departmentRepository).delete(department);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        verify(redisLockTaskScheduler).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );

        verify(valueOperations).setIfAbsent(anyString(), anyString(), any(Duration.class));
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }

    @Test
    void shouldThrowDepartmentNotFoundExceptionWhenDeletingNonexistentDepartment() {

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        any(Runnable.class),
                        any(Duration.class)
                );
        when(departmentRepository.findById(99L))
                .thenReturn(Optional.empty());

        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        assertThrows(DepartmentNotFoundException.class, () ->
                departmentService.deleteDepartment(99L));

        //verify
        verify(departmentRepository).findById(99L);
        verify(departmentRepository, never()).delete(any(Department.class));
        verify(departmentRepository, never()).flush();
        verify(cacheManager, never()).getCache(any());
        verify(redisLockTaskScheduler).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );
        verify(valueOperations).setIfAbsent(anyString(), anyString(), any(Duration.class));
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }

    //    Department has employees.
    @Test
    void shouldThrowDepartmentHasEmployeesExceptionWhenDeletingDepartment() {
        Department department = new Department();
        department.setName("HR");
        department.setId(99L);

        Employee employee = new Employee();
        employee.setName("Mutuku");
        employee.setEmail("mutuku@mail.com");
        employee.setDepartment(department);
        employee.setSalary(40000.0);

        department.setEmployees(new ArrayList<>(List.of(employee)));

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        any(Runnable.class),
                        any(Duration.class)
                );
        when(departmentRepository.findById(99L))
                .thenReturn(Optional.of(department));

        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        assertThrows(DepartmentHasEmployeesException.class, () ->
                departmentService.deleteDepartment(99L));

        verify(departmentRepository).findById(99L);
        verify(departmentRepository, never()).delete(any(Department.class));
        verify(departmentRepository, never()).flush();
        verify(cacheManager, never()).getCache(any());
        verify(valueOperations).setIfAbsent(
                anyString(), anyString(), any(Duration.class));
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }

    //    Redis lock acquisition timeout.
    @Test
    void shouldThrowExceptionWhenRedisLockAcquisitionTimesOutDuringDeletion() {
        Department department = new Department();
        department.setName("HR");
        department.setId(99L);

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(false);

        assertThrows(IllegalStateException.class, () ->
                departmentService.deleteDepartment(department.getId()));

        verify(departmentRepository, never()).findById(99L);
        verify(departmentRepository, never()).flush();
        verify(cacheManager, never()).getCache(any());
        verify(valueOperations, atLeast(2)).setIfAbsent(
                anyString(), anyString(), any(Duration.class));
        verify(redisLockTaskScheduler, never()).scheduleAtFixedRate(
                any(Runnable.class), any(Duration.class));
        verify(stringRedisTemplate, never()).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture, never()).cancel(false);

    }

    //    Redis acquisition throws an exception.
    @Test
    void shouldThrowExceptionWhenRedisLockAcquisitionFailsDuringDeletion() {
        Department department = new Department();
        department.setName("HR");
        department.setId(99L);

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        doThrow(new DataAccessException("Redis is unavailable") {
        }).when(valueOperations).setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        );

        IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
                departmentService.deleteDepartment(99L));

        assertEquals("Cannot acquire Redis lock for department deletion.", exception.getMessage());

        verify(redisLockTaskScheduler, never())
                .scheduleAtFixedRate(any(Runnable.class), any(Duration.class));
        verify(departmentRepository, never()).findById(99L);
        verify(stringRedisTemplate, never())
                .execute(any(RedisScript.class), anyList(), anyString());

    }

    //    Lock lost before database lookup.
    @Test
    void shouldAbortDeletionWhenLockIsLostBeforeDatabaseLookup() {
        Department department = new Department();
        department.setName("HR");
        department.setId(99L);

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                anyList(),
                anyString(),
                any()
        )).thenReturn(0L);

        doAnswer(invocationOnMock -> {
            Runnable renewal = invocationOnMock.getArgument(0);
            renewal.run();
            return renewalFuture;
        }).when(redisLockTaskScheduler).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );
        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
                departmentService.deleteDepartment(department.getId()));

        assertEquals("Redis lock ownership lost.", exception.getMessage());

        verify(departmentRepository, never()).findById(99L);
        verify(departmentRepository, never()).flush();
        verify(departmentRepository, never()).delete(department);
        verify(cacheManager, never()).getCache(any());
        verify(valueOperations).setIfAbsent(anyString(), anyString(), any(Duration.class));
        verify(redisLockTaskScheduler).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }

    //    Lock lost after deletion/flush.
    @Test
    void shouldAbortDeletionWhenLockIsLostAfterFlush() {
        Department department = new Department();
        department.setName("HR");
        department.setId(99L);

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        captor.capture(),
                        any(Duration.class)
                );
        when(stringRedisTemplate.execute(
                any(RedisScript.class),
                anyList(),
                anyString(),
                any()
        )).thenReturn(0L);

        when(departmentRepository.findById(99L))
                .thenReturn(Optional.of(department));
        doAnswer(invocationOnMock -> {
            Runnable renewTask = captor.getValue();
            renewTask.run();
            return null;
        }).when(departmentRepository).flush();

        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        TransactionSynchronizationManager.initSynchronization();
        try {
            IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
                    departmentService.deleteDepartment(department.getId()));
            assertEquals("Redis lock ownership lost. Aborting deletion.",
                    exception.getMessage());

            verify(departmentRepository).findById(99L);
            verify(departmentRepository).flush();
            verify(departmentRepository).delete(department);
            verify(cacheManager, never()).getCache(anyString());

        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        verify(valueOperations).setIfAbsent(anyString(), anyString(), any(Duration.class));
        verify(redisLockTaskScheduler).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }

    //interrupted exception of 50ms
    @Test
    void shouldThrowExceptionWhenInterruptedWhileWaitingForRedisLock() {
        Department department = new Department();
        department.setName("HR");
        department.setId(99L);

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        //interruption of 50ms
        doAnswer(invocationOnMock -> {
            Thread.currentThread().interrupt();
            return false;
        }).when(valueOperations).setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> departmentService.deleteDepartment(department.getId())
        );

        assertEquals(
                "Interrupted while waiting for Redis lock.",
                exception.getMessage()
        );

        verify(departmentRepository, never()).delete(department);
        verify(departmentRepository, never()).findById(anyLong());
        verify(redisLockTaskScheduler, never())
                .scheduleAtFixedRate(any(Runnable.class), any(Duration.class));
        verify(stringRedisTemplate, never()).execute(
                any(RedisScript.class), anyList(), anyString()
        );

    }

    //redis refuses to release the lock
    @Test
    void shouldCompleteDeletionWhenRedisLockReleaseFails() {
        Department department = new Department();
        department.setName("HR");
        department.setId(99L);
        department.setEmployees(new ArrayList<>());

        when(cacheManager.getCache("departments"))
                .thenReturn(departmentCache);
        when(cacheManager.getCache("department-lists"))
                .thenReturn(listCache);

        when(stringRedisTemplate.opsForValue())
                .thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(
                anyString(),
                anyString(),
                any(Duration.class)
        )).thenReturn(true);

        doReturn(renewalFuture)
                .when(redisLockTaskScheduler).scheduleAtFixedRate(
                        any(Runnable.class),
                        any(Duration.class)
                );
        when(departmentRepository.findById(99L))
                .thenReturn(Optional.of(department));

        doAnswer(invocationOnMock -> {
            TransactionCallback<?> callback = invocationOnMock.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        }).when(transactionTemplate).execute(any());

        doThrow(new DataAccessException("Redis unavailable") {})
                .when(stringRedisTemplate).execute(
                        any(RedisScript.class),
                        anyList(),
                        anyString()
                );
        TransactionSynchronizationManager.initSynchronization();
        try {
            departmentService.deleteDepartment(99L);

            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);


            verify(departmentRepository).findById(99L);
            verify(departmentRepository).flush();
            verify(departmentCache).evict(99L);
            verify(listCache).evict("all");
            verify(departmentRepository).delete(department);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        verify(redisLockTaskScheduler).scheduleAtFixedRate(
                any(Runnable.class),
                any(Duration.class)
        );

        verify(valueOperations).setIfAbsent(anyString(), anyString(), any(Duration.class));
        verify(stringRedisTemplate).execute(
                any(RedisScript.class),
                anyList(),
                anyString()
        );
        verify(renewalFuture).cancel(false);

    }


}
