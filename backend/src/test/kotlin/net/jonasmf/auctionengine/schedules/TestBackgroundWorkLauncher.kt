package net.jonasmf.auctionengine.schedules

/** Runs every task at once on the calling thread. */
internal fun immediateBackgroundWorkLauncher(): BackgroundWorkLauncher = BackgroundWorkLauncher({ it.run() }, { _, command -> command.run() })
