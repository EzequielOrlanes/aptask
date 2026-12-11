package com.aptasks.config

import com.aptasks.dto.task.WeeklyBoardResponse
import com.aptasks.dto.task.WeeklyTaskResponse
import com.fasterxml.jackson.databind.JavaType
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.cache.Cache
import org.springframework.cache.annotation.CacheEvict
import org.springframework.cache.annotation.CachingConfigurer
import org.springframework.cache.annotation.EnableCaching
import org.springframework.cache.interceptor.CacheErrorHandler
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.Ordered
import org.springframework.data.redis.cache.RedisCacheConfiguration
import org.springframework.data.redis.cache.RedisCacheManager
import org.springframework.data.redis.connection.RedisConnectionFactory
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair
import java.time.Duration

const val WEEKLY_TASKS_CACHE = "weeklyTasks"
const val WEEKLY_BOARD_CACHE = "weeklyBoard"

internal fun cacheObjectMapper() = jacksonObjectMapper()
    .registerModule(JavaTimeModule())
    .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)

/** Invalida os caches da semana depois que o método (e a transação dele) terminam com sucesso. */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@CacheEvict(cacheNames = [WEEKLY_TASKS_CACHE, WEEKLY_BOARD_CACHE], allEntries = true)
annotation class EvictWeeklyCaches

/**
 * Cache Redis das leituras da semana (`GET /tasks/weekly` e `GET /tasks/board`).
 *
 * A ordem do aspecto de cache fica um nível acima da transação (que usa LOWEST_PRECEDENCE): o
 * `@CacheEvict` dos métodos de escrita roda depois do commit, então uma leitura concorrente não
 * repovoa o cache com o dado antigo.
 */
@Configuration
@EnableCaching(order = Ordered.LOWEST_PRECEDENCE - 1)
class CacheConfig(
    @Value("\${cache.weekly.ttl:PT5M}") private val ttl: String
) : CachingConfigurer {

    @Bean
    fun cacheManager(connectionFactory: RedisConnectionFactory): RedisCacheManager {
        // Os DTOs são data classes finais sem tipo no JSON, então cada cache guarda o tipo esperado.
        val mapper = cacheObjectMapper()
        val listOfTasks = mapper.typeFactory.constructCollectionType(List::class.java, WeeklyTaskResponse::class.java)
        val board = mapper.typeFactory.constructType(WeeklyBoardResponse::class.java)

        fun cacheFor(type: JavaType) = RedisCacheConfiguration.defaultCacheConfig()
            .entryTtl(Duration.parse(ttl))
            .prefixCacheNameWith("aptasks:")
            .disableCachingNullValues()
            .serializeValuesWith(SerializationPair.fromSerializer(Jackson2JsonRedisSerializer<Any>(mapper, type)))

        return RedisCacheManager.builder(connectionFactory)
            .withCacheConfiguration(WEEKLY_TASKS_CACHE, cacheFor(listOfTasks))
            .withCacheConfiguration(WEEKLY_BOARD_CACHE, cacheFor(board))
            .disableCreateOnMissingCache()
            .build()
    }

    /**
     * Redis fora do ar não pode derrubar a API: a falha é registrada e a chamada segue para o banco.
     * Se a falha for ao invalidar, o dado antigo fica no máximo até o TTL expirar.
     */
    override fun errorHandler(): CacheErrorHandler = object : CacheErrorHandler {
        override fun handleCacheGetError(e: RuntimeException, cache: Cache, key: Any) =
            log.warn("Falha ao ler o cache {} ({}): {}", cache.name, key, e.message)

        override fun handleCachePutError(e: RuntimeException, cache: Cache, key: Any, value: Any?) =
            log.warn("Falha ao gravar o cache {} ({}): {}", cache.name, key, e.message)

        override fun handleCacheEvictError(e: RuntimeException, cache: Cache, key: Any) =
            log.error("Falha ao invalidar o cache {} ({}); o dado pode ficar velho até o TTL: {}", cache.name, key, e.message)

        override fun handleCacheClearError(e: RuntimeException, cache: Cache) =
            log.error("Falha ao limpar o cache {}; o dado pode ficar velho até o TTL: {}", cache.name, e.message)
    }

    private companion object {
        private val log = LoggerFactory.getLogger(CacheConfig::class.java)
    }
}
