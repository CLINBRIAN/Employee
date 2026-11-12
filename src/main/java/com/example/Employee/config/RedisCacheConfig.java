package com.example.Employee.config;


import com.example.Employee.dto.DepartmentResponse;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.type.TypeFactory;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

@Configuration                   //This tells Spring that this class contains configuration instructions.
public class RedisCacheConfig implements CachingConfigurer { //Spring reads this class during application startup and registers the beans defined inside it.
    //CachingConfigurer allows us to tell Spring which custom error handler to use for cache operations.

    @Bean
    public RedisCacheConfiguration redisCacheConfiguration() {

        return RedisCacheConfiguration.defaultCacheConfig() //This creates a default Redis cache configuration
                .entryTtl((key, value) -> Duration.ofMinutes(10).plusSeconds(ThreadLocalRandom.current().nextLong(0, 121))) //TTL jitter time included
                .serializeValuesWith(
                        RedisSerializationContext.SerializationPair
                                .fromSerializer(RedisSerializer.json())
                );
    }

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory, RedisCacheConfiguration redisCacheConfiguration) {
        //explicitly define List<DepartmentResponse>
        JavaType listType = TypeFactory.createDefaultInstance().constructCollectionType(List.class, DepartmentResponse.class);

        RedisSerializer<List<DepartmentResponse>> listSerializer = new JacksonJsonRedisSerializer<>(listType);

        //keep existing configuration but replace its value serializer
        RedisCacheConfiguration listConfiguration = redisCacheConfiguration
                .disableCachingNullValues()
                .serializeValuesWith(
                        RedisSerializationContext.SerializationPair
                                .fromSerializer(listSerializer));

        //for missing departments cache
        RedisCacheConfiguration missingConfiguration = redisCacheConfiguration.entryTtl(Duration.ofSeconds(30));

        RedisCacheManager manager = RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(redisCacheConfiguration)
                .withCacheConfiguration("department-lists", listConfiguration)
                .withCacheConfiguration("departments", redisCacheConfiguration)
                .withCacheConfiguration("missing-departments", missingConfiguration)
                .enableStatistics()
                .build();

        return manager;
    }

    @Override
    @Bean
    public CacheErrorHandler errorHandler() {
        return new RedisCacheErrorHandler();
    }

    //for Lock renewal- extending time for a first request to prevent it from expiring before done collecting data from mySQL
    @Bean
    public TaskScheduler redisLockTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2); //This tells Spring to create two worker threads for scheduled tasks.
        scheduler.setThreadNamePrefix("redis-lock-renewal-");
        return scheduler;
    }
}