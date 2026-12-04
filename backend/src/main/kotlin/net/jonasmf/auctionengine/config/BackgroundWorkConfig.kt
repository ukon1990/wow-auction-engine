package net.jonasmf.auctionengine.config

import net.jonasmf.auctionengine.schedules.PriorityWorkExecutor
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor

/**
 * Two lanes for background work, so it cannot use up the database pool: auction updates get threads of their own
 * (one per game version), everything else shares [backgroundWorkExecutor], a small queue ordered by priority.
 */
@Configuration(proxyBeanMethods = false)
class BackgroundWorkConfig {
    @Bean(destroyMethod = "close")
    fun backgroundWorkExecutor(
        @Value("\${app.background-work.pool-size:1}") poolSize: Int,
        @Value("\${app.background-work.thread-name-prefix:background-work-}") threadNamePrefix: String,
        @Value("\${app.background-work.await-shutdown-seconds:60}") awaitShutdownSeconds: Long,
    ): PriorityWorkExecutor = PriorityWorkExecutor(poolSize, threadNamePrefix, awaitShutdownSeconds)

    @Bean
    fun auctionWorkExecutor(
        @Value("\${app.background-work.auction-pool-size:3}") poolSize: Int,
        @Value("\${app.background-work.await-shutdown-seconds:60}") awaitShutdownSeconds: Int,
    ): ThreadPoolTaskExecutor =
        ThreadPoolTaskExecutor().apply {
            corePoolSize = poolSize
            maxPoolSize = poolSize
            setThreadNamePrefix("auction-work-")
            setWaitForTasksToCompleteOnShutdown(true)
            setAwaitTerminationSeconds(awaitShutdownSeconds)
        }
}
