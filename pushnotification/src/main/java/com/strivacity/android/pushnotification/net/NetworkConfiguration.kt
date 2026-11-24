package com.strivacity.android.pushnotification.net

/**
 * Supplies extra headers for each HTTP request the SDK makes.
 *
 * Called synchronously, possibly concurrently: should return quickly and shouldn't block. Headers the SDK
 * sets itself win over conflicting entries, except `User-Agent`. If it throws, the SDK call fails
 * with a [com.strivacity.android.pushnotification.model.NetworkException].
 */
public fun interface CustomRequestHeaderProvider {
    /**
     * @param url The request URL as a string.
     * @param method The HTTP method (e.g. `"GET"`, `"POST"`).
     * @param requestBody The request body, or `null` if the request has no body.
     */
    public fun provide(
        url: String,
        method: String,
        requestBody: Any?,
    ): Map<CustomHeaderFieldName, String>
}

/** A header field name. */
public typealias CustomHeaderFieldName = String

public data class NetworkConfiguration
    @JvmOverloads
    constructor(
        val customRequestHeaderProvider: CustomRequestHeaderProvider? = null,
    )
