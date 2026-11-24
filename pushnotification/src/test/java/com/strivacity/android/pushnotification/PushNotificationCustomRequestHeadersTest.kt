package com.strivacity.android.pushnotification

import com.strivacity.android.pushnotification.fakes.FakePushNotificationStorage
import com.strivacity.android.pushnotification.fakes.RecordingLogging
import com.strivacity.android.pushnotification.model.ChallengeResolution
import com.strivacity.android.pushnotification.model.DeviceTokenType
import com.strivacity.android.pushnotification.model.EnrollmentGrant
import com.strivacity.android.pushnotification.model.NetworkException
import com.strivacity.android.pushnotification.net.CustomRequestHeaderProvider
import com.strivacity.android.pushnotification.net.NetworkConfiguration
import com.strivacity.android.pushnotification.support.approveDenyResponseBody
import com.strivacity.android.pushnotification.support.assertThrows
import com.strivacity.android.pushnotification.support.bodyText
import com.strivacity.android.pushnotification.support.createTestPushNotificationSdk
import com.strivacity.android.pushnotification.support.envelopeMessageData
import com.strivacity.android.pushnotification.support.failIfCalled
import com.strivacity.android.pushnotification.support.respondJson
import com.strivacity.android.pushnotification.support.respondSuccess
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exercises the custom request header provider through [PushNotificationInterface]. One test per
 * independently-verifiable outcome.
 */
class PushNotificationCustomRequestHeadersTest {
    private val issuer = "https://issuer.example.com"
    private val accountId = "account-1"
    private val challengeId = "challenge-1"
    private val grant = EnrollmentGrant(issuer, "ott-1", accountId, "Jane")

    // --- delivery ---

    @Test
    fun `the custom header is sent`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val sdk = sdk(provider("x-test" to "v"), requests)

            sdk.updateToken()

            assertEquals("v", requests.single().headers["x-test"])
        }

    @Test
    fun `the provider receives the request url and method`() =
        runTest {
            val calls = mutableListOf<ProviderCall>()
            val sdk = sdk(provider(calls = calls))

            sdk.updateToken()

            assertEquals("$issuer/pushNotification/api/v1/updateToken", calls.single().url)
            assertEquals("POST", calls.single().method)
        }

    @Test
    fun `the provider receives a challengeId as one percent-encoded path segment`() =
        runTest {
            val calls = mutableListOf<ProviderCall>()
            val sdk = sdk(provider(calls = calls))

            runCatching { sdk.fetchChallenge("a/b?c") }

            assertEquals("$issuer/pushNotification/api/v1/actions/a%2Fb%3Fc", calls.single().url)
        }

    @Test
    fun `the provider receives no body for the challenge request`() =
        runTest {
            val calls = mutableListOf<ProviderCall>()
            val sdk = sdk(provider(calls = calls))

            sdk.fetchChallenge()

            assertNull(calls.single().body)
        }

    @Test
    fun `the provider receives a text body as a String`() =
        runTest {
            val calls = mutableListOf<ProviderCall>()
            val requests = mutableListOf<HttpRequestData>()
            val sdk = sdk(provider(calls = calls), requests)

            sdk.updateToken()

            assertEquals(requests.single().bodyText(), calls.single().body)
        }

    @Test
    fun `the provider is called once per SDK call`() =
        runTest {
            val calls = mutableListOf<ProviderCall>()
            val sdk = sdk(provider(calls = calls))

            sdk.updateToken()

            assertEquals(1, calls.size)
        }

    @Test
    fun `multiple custom headers are all sent`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val sdk = sdk(provider("x-a" to "1", "x-b" to "2", "x-c" to "3"), requests)

            sdk.updateToken()

            val headers = requests.single().headers
            assertEquals(listOf("1", "2", "3"), listOf(headers["x-a"], headers["x-b"], headers["x-c"]))
        }

    @Test
    fun `an empty header map leaves the request unchanged`() =
        runTest {
            val withoutProvider = mutableListOf<HttpRequestData>()
            val withEmptyProvider = mutableListOf<HttpRequestData>()

            sdk(null, withoutProvider).updateToken()
            sdk(provider(), withEmptyProvider).updateToken()

            assertEquals(
                withoutProvider
                    .single()
                    .headers
                    .entries()
                    .map { it.key to it.value },
                withEmptyProvider
                    .single()
                    .headers
                    .entries()
                    .map { it.key to it.value },
            )
        }

    @Test
    fun `no provider sends no custom header`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val sdk = sdk(null, requests)

            sdk.updateToken()

            assertNull(requests.single().headers["x-test"])
        }

    @Test
    fun `the provider is asked again for every call`() =
        runTest {
            var counter = 0
            val requests = mutableListOf<HttpRequestData>()
            val sdk =
                sdk(
                    CustomRequestHeaderProvider { _, _, _ -> mapOf("x-count" to (++counter).toString()) },
                    requests,
                )

            sdk.updateToken()
            sdk.updateToken()

            assertEquals(listOf("1", "2"), requests.map { it.headers["x-count"] })
        }

    @Test
    fun `x-sty- prefixed and other headers are both sent`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val sdk = sdk(provider("x-sty-a" to "1", "x-other" to "2"), requests)

            sdk.updateToken()

            val headers = requests.single().headers
            assertEquals("1", headers["x-sty-a"])
            assertEquals("2", headers["x-other"])
        }

    @Test
    fun `an empty header value is sent as an empty value`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val sdk = sdk(provider("x-empty" to ""), requests)

            sdk.updateToken()

            assertEquals("", requests.single().headers["x-empty"])
        }

    // --- precedence ---

    @Test
    fun `a custom Authorization header does not replace the SDK's`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val sdk = sdk(provider(HttpHeaders.Authorization to "Bearer custom-token"), requests, enrolled = false)

            sdk.enroll()

            assertEquals(listOf("Bearer ott-1"), requests.single().headers.getAll(HttpHeaders.Authorization))
        }

    @Test
    fun `a custom Content-Type header does not replace the SDK's`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val sdk = sdk(provider(HttpHeaders.ContentType to "text/plain"), requests)

            sdk.updateToken()

            assertEquals(
                "application/jwt",
                requests
                    .single()
                    .body.contentType
                    .toString(),
            )
        }

    @Test
    fun `conflicting header names are matched case-insensitively`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val sdk = sdk(provider("authorization" to "Bearer custom-token"), requests, enrolled = false)

            sdk.enroll()

            assertEquals(listOf("Bearer ott-1"), requests.single().headers.getAll(HttpHeaders.Authorization))
        }

    @Test
    fun `a non-conflicting header is still sent next to a dropped one`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val sdk =
                sdk(
                    provider(HttpHeaders.Authorization to "Bearer custom-token", "x-test" to "v"),
                    requests,
                    enrolled = false,
                )

            sdk.enroll()

            assertEquals("v", requests.single().headers["x-test"])
        }

    @Test
    fun `a dropped custom header is logged by name`() =
        runTest {
            val logging = RecordingLogging()
            val sdk =
                sdk(provider(HttpHeaders.Authorization to "Bearer custom-token"), enrolled = false, logging = logging)

            sdk.enroll()

            assertTrue(logging.lines.contains("WARN Dropped header: ${HttpHeaders.Authorization}"))
        }

    @Test
    fun `the value of a dropped custom header is not logged`() =
        runTest {
            val logging = RecordingLogging()
            val sdk =
                sdk(provider(HttpHeaders.Authorization to "Bearer custom-token"), enrolled = false, logging = logging)

            sdk.enroll()

            assertTrue(logging.lines.none { it.contains("custom-token") })
        }

    @Test
    fun `a custom header that is sent is not logged`() =
        runTest {
            val logging = RecordingLogging()
            val sdk = sdk(provider("x-test" to "secret-value"), logging = logging)

            sdk.updateToken()

            assertTrue(logging.lines.none { it.contains("x-test") || it.contains("secret-value") })
        }

    @Test
    fun `a custom User-Agent replaces the default`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val sdk = sdk(provider(HttpHeaders.UserAgent to "my-app/1.0"), requests)

            sdk.updateToken()

            assertEquals(listOf("my-app/1.0"), requests.single().headers.getAll(HttpHeaders.UserAgent))
        }

    // --- failure ---

    @Test
    fun `a provider that throws fails the call with NetworkException`() =
        runTest {
            val failure = IllegalStateException("boom")
            val sdk = sdk(CustomRequestHeaderProvider { _, _, _ -> throw failure }, failIfReached = true)

            val thrown = assertThrows<NetworkException> { sdk.updateToken() }

            assertSame(failure, thrown.cause)
        }

    @Test
    fun `a provider that throws prevents the request from being sent`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val sdk = sdk(CustomRequestHeaderProvider { _, _, _ -> error("boom") }, requests)

            runCatching { sdk.updateToken() }

            assertTrue("no request should have been sent", requests.isEmpty())
        }

    @Test
    fun `a provider that throws during enrollment leaves no key behind`() =
        runTest {
            val storage = FakePushNotificationStorage()
            val sdk = sdk(CustomRequestHeaderProvider { _, _, _ -> error("boom") }, enrolled = false, storage = storage)

            runCatching { sdk.enroll() }

            assertNull(storage.getPublicKey(issuer, accountId))
        }

    @Test
    fun `a provider that throws during unenrollment still removes the local key`() =
        runTest {
            val storage = FakePushNotificationStorage()
            val sdk = sdk(CustomRequestHeaderProvider { _, _, _ -> error("boom") }, storage = storage)

            assertThrows<NetworkException> { sdk.unenroll() }

            assertNull(storage.getPublicKey(issuer, accountId))
        }

    @Test
    fun `a provider that throws CancellationException is not wrapped`() =
        runTest {
            val sdk = sdk(CustomRequestHeaderProvider { _, _, _ -> throw CancellationException("cancelled") })

            assertThrows<CancellationException> { sdk.updateToken() }
        }

    // --- concurrency ---

    @Test
    fun `concurrent calls each get the headers computed for their own request`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val sdk = sdk(CustomRequestHeaderProvider { url, _, _ -> mapOf("x-url" to url) }, requests)

            (1..20).map { async { sdk.fetchChallenge("challenge-$it") } }.awaitAll()

            assertEquals(20, requests.size)
            requests.forEach { assertEquals(it.url.toString(), it.headers["x-url"]) }
        }

    // --- API shape ---

    @Test
    fun `PushNotification can be built with or without a NetworkConfiguration`() {
        val storage = FakePushNotificationStorage()

        PushNotification(storage)
        PushNotification(storage, networkConfiguration = NetworkConfiguration())
        PushNotification(
            storage,
            networkConfiguration = NetworkConfiguration(CustomRequestHeaderProvider { _, _, _ -> emptyMap() }),
        )
    }

    // --- helpers ---

    private data class ProviderCall(
        val url: String,
        val method: String,
        val body: Any?,
    )

    private fun provider(
        vararg headers: Pair<String, String>,
        calls: MutableList<ProviderCall>? = null,
    ) = CustomRequestHeaderProvider { url, method, body ->
        calls?.add(ProviderCall(url, method, body))
        headers.toMap()
    }

    @Suppress("LongParameterList")
    private suspend fun sdk(
        provider: CustomRequestHeaderProvider?,
        requests: MutableList<HttpRequestData> = mutableListOf(),
        enrolled: Boolean = true,
        storage: FakePushNotificationStorage = FakePushNotificationStorage(),
        failIfReached: Boolean = false,
        logging: Logging? = null,
    ): PushNotification {
        if (enrolled) storage.createEnrollment(issuer, accountId, userName = null, deviceName = null)
        return createTestPushNotificationSdk(storage, logging, NetworkConfiguration(provider)) { request ->
            if (failIfReached) return@createTestPushNotificationSdk failIfCalled()
            requests.add(request)
            if (request.method == HttpMethod.Get) respondJson(approveDenyResponseBody()) else respondSuccess()
        }
    }

    private suspend fun PushNotification.enroll() =
        enrollDevice(grant, "token-abc", DeviceTokenType.FCM_TOKEN, "device")

    private suspend fun PushNotification.unenroll() = unenrollDevice(issuer, accountId)

    private suspend fun PushNotification.fetchChallenge(id: String = challengeId) =
        handleMessage(envelopeMessageData(issuer, accountId, id))

    private suspend fun PushNotification.updateToken() =
        updateDeviceToken(issuer, accountId, "token-abc", DeviceTokenType.FCM_TOKEN)
}
