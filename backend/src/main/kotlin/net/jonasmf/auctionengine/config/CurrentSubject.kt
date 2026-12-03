package net.jonasmf.auctionengine.config

/** JWT subject on routes that require authentication. */
fun requireSubject(): String = authenticatedSubject() ?: error("Authenticated JWT subject is required")
