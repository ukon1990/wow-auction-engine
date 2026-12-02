package net.jonasmf.auctionengine.config

import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken

/** The JWT subject of the current request, or null when anonymous. */
fun authenticatedSubject(): String? = (SecurityContextHolder.getContext().authentication as? JwtAuthenticationToken)?.token?.subject
