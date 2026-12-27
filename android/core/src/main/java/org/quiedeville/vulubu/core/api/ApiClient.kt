package org.quiedeville.vulubu.core.api

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.Collections
import java.util.Optional
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import org.quiedeville.vulubu.core.model.WorkType
import retrofit2.HttpException
import retrofit2.Retrofit

/** Where the JWT pair lives; the app keeps it encrypted (specifications.md § 6.1). */
interface TokenStore {
    val access: String?
    val refresh: String?

    fun save(tokens: TokenPair)

    fun clear()
}

val VulubuJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = true
    encodeDefaults = true
}

/**
 * The versions the release app sends when it logs in, for anonymous stats (#37):
 * nothing that identifies the user or the device.
 */
data class ClientVersion(val appVersion: String, val androidSdk: Int)

object ApiClient {
    private val JSON_TYPE = "application/json".toMediaType()

    fun okHttp(
        tokens: TokenStore,
        baseUrl: String,
        clientVersion: ClientVersion? = null,
        onLoggedOut: () -> Unit = {
        }
    ): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(BearerInterceptor(tokens))
        .addInterceptor(TypesInterceptor())
        .apply { clientVersion?.let { addInterceptor(ClientVersionInterceptor(it)) } }
        .authenticator(RefreshAuthenticator(tokens, baseUrl, onLoggedOut))
        .build()

    fun create(baseUrl: String, client: OkHttpClient): VulubuApi = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(VulubuJson.asConverterFactory(JSON_TYPE))
        .build()
        .create(VulubuApi::class.java)

    /** Adds `Authorization: Bearer <access>` when logged in. */
    class BearerInterceptor(private val tokens: TokenStore) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val access = tokens.access
            val request = chain.request()
            if (access == null ||
                request.header("Authorization") != null
            ) {
                return chain.proceed(request)
            }
            return chain.proceed(
                request.newBuilder().header("Authorization", "Bearer $access").build()
            )
        }
    }

    /**
     * Issue #17: tells the server which work types this app knows. Without the header (apps
     * up to 0.7.x) the server leaves videos out, since those apps throw on an unknown type.
     */
    class TypesInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response = chain.proceed(
            chain.request().newBuilder().header(TYPES_HEADER, TYPES).build()
        )

        companion object {
            const val TYPES_HEADER = "X-Vulubu-Types"
            val TYPES = WorkType.entries.joinToString(",") { it.apiValue }
        }
    }

    /**
     * Adds the app and Android versions to the two login calls only (#37), as custom
     * headers: not the User-Agent, which web server logs keep next to the IP address.
     */
    class ClientVersionInterceptor(private val version: ClientVersion) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val path = request.url.encodedPath
            if (request.method != "POST" || LOGIN_PATHS.none { path.endsWith(it) }) {
                return chain.proceed(request)
            }
            return chain.proceed(
                request.newBuilder()
                    .header(APP_VERSION_HEADER, version.appVersion)
                    .header(ANDROID_SDK_HEADER, version.androidSdk.toString())
                    .build()
            )
        }

        companion object {
            const val APP_VERSION_HEADER = "X-Vulubu-Version"
            const val ANDROID_SDK_HEADER = "X-Android-Sdk"
            private val LOGIN_PATHS = listOf("/auth/token/", "/auth/google/")
        }
    }

    /**
     * On a 401, swaps the refresh token for a new pair once (the refresh token
     * rotates), then replays the request. A refused refresh logs out.
     */
    class RefreshAuthenticator(
        private val tokens: TokenStore,
        private val baseUrl: String,
        private val onLoggedOut: () -> Unit
    ) : Authenticator {
        private val plain = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).build()

        override fun authenticate(route: Route?, response: Response): Request? {
            if (response.request.url.encodedPath.contains("/auth/")) return null
            if (response.priorResponse != null) return null // already retried once
            synchronized(this) {
                val sent = response.request.header("Authorization")?.removePrefix("Bearer ")
                val current = tokens.access
                if (current != null && current != sent) return withToken(response.request, current)
                val refresh = tokens.refresh ?: return null
                val body = VulubuJson.encodeToString(
                    RefreshRequest.serializer(),
                    RefreshRequest(refresh)
                )
                val call = Request.Builder()
                    .url(baseUrl.trimEnd('/') + "/auth/token/refresh/")
                    .post(body.toRequestBody(JSON_TYPE))
                    .build()
                val refreshed =
                    runCatching { plain.newCall(call).execute() }.getOrNull() ?: return null
                refreshed.use {
                    if (it.code == 401 || it.code == 400) {
                        tokens.clear()
                        onLoggedOut()
                        return null
                    }
                    if (!it.isSuccessful) return null
                    val pair = VulubuJson.decodeFromString(TokenPair.serializer(), it.body.string())
                    tokens.save(pair)
                    return withToken(response.request, pair.access)
                }
            }
        }

        private fun withToken(request: Request, access: String) =
            request.newBuilder().header("Authorization", "Bearer $access").build()
    }
}

private val parsedErrors = Collections.synchronizedMap(
    WeakHashMap<HttpException, Optional<ApiError>>()
)

/**
 * The API error of a failed call, when the server sent one. The error body can
 * be read only once: the result is kept for the next callers.
 */
fun Throwable.apiError(): ApiError? {
    val http = this as? HttpException ?: return null
    return parsedErrors.getOrPut(http) {
        val text = runCatching { http.response()?.errorBody()?.string() }.getOrNull()
        Optional.ofNullable(
            text?.let {
                runCatching { VulubuJson.decodeFromString(ApiError.serializer(), it) }.getOrNull()
            }
        )
    }.orElse(null)
}
