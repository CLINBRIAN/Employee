package com.example.Employee;

import com.example.Employee.dto.DepartmentResponse;
import com.example.Employee.exception.DepartmentNotFoundException;
import com.example.Employee.model.Department;
import com.example.Employee.repository.DepartmentRepository;
import com.example.Employee.service.DepartmentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ScheduledFuture;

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
        when(cacheManager.getCache("departments")).thenReturn(departmentCache);
        when(cacheManager.getCache("missing-departments")).thenReturn(cacheMissing);

        when(cacheMissing.get(departmentId, Boolean.class)).thenReturn(null);
        when(departmentCache.get(departmentId, DepartmentResponse.class)).thenReturn(cachedResponse);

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
        when(cacheManager.getCache("departments")).thenReturn(departmentCache);
        when(departmentRepository.findById(departmentId))
                .thenReturn(Optional.of(department));
        //the cache returns null
        when(departmentCache.get(departmentId, DepartmentResponse.class))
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

    //tries to acquire the lock but the lock is never released
    @Test
    void shouldThrowExceptionWhenRedisLockAcquisitionTimesOut() {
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


//    Creation	Successful creation and cache eviction

//    Update	Successful update and cache invalidation
//    Deletion	Successful deletion and cache eviction

//    Distributed locking	Lock acquisition, release and renewal
//    Redis failures	Service behaviour when Redis is unavailable


//    Successful retrieval	Lock released
//    Department not found	Lock released
//    Cache hit	Lock released
//    Lock acquisition failure	No release by a request that never acquired it
//    Lock ownership changed	Another owner's lock is not deleted
}
