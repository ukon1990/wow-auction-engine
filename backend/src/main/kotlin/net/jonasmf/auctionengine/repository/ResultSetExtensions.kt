package net.jonasmf.auctionengine.repository

import java.sql.ResultSet

/** The column's value, or null when it is SQL NULL. */
internal fun ResultSet.getNullableLong(column: String): Long? = getLong(column).takeUnless { wasNull() }

/** The column's value, or null when it is SQL NULL. */
internal fun ResultSet.getNullableInt(column: String): Int? = getInt(column).takeUnless { wasNull() }
