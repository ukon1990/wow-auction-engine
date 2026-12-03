package net.jonasmf.auctionengine.config

import net.jonasmf.auctionengine.gamedata.map.FakeGameFiles
import net.jonasmf.auctionengine.gamedata.map.GameFiles
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary

/** Keeps Spring integration tests from reading game files from wago.tools. */
@TestConfiguration(proxyBeanMethods = false)
class FakeGameFilesConfig {
    @Bean
    @Primary
    fun fakeGameFiles(): GameFiles = FakeGameFiles()
}
