package com.islam9lam.namazwidget

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URI
import java.nio.charset.Charset
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

/** Transport only for known public prayer-schedule endpoints. */
class ScheduleHttp(private val context: Context?) {
    fun get(url: String, timeoutMillis: Int): String {
        val response = fetch(url, timeoutMillis)
        return response.bytes.toString(response.charset ?: Charsets.UTF_8)
    }

    fun getDocument(url: String, timeoutMillis: Int): Document {
        val response = fetch(url, timeoutMillis)
        return ByteArrayInputStream(response.bytes).use { input ->
            Jsoup.parse(input, response.charset?.name(), response.url.toString())
        }
    }

    private fun fetch(url: String, timeoutMillis: Int): Response {
        val target = validateScheduleUrl(url)
        val defaultFailure = try {
            return request(target, timeoutMillis, null)
        } catch (failure: IOException) {
            failure
        }

        for (network in directNetworks()) {
            try {
                Log.i(TAG, "Trying available direct network for ${target.host}")
                val response = request(target, timeoutMillis, network)
                Log.i(TAG, "Schedule downloaded through available direct network: ${target.host}")
                return response
            } catch (failure: IOException) {
                defaultFailure.addSuppressed(failure)
            } catch (failure: SecurityException) {
                // Android or VPN policy can forbid access to this network.
                defaultFailure.addSuppressed(failure)
            }
        }
        throw defaultFailure
    }

    @Suppress("DEPRECATION")
    private fun directNetworks(): List<Network> {
        val manager = context?.getSystemService(ConnectivityManager::class.java)
            ?: return emptyList()
        return try {
            val active = manager.activeNetwork ?: return emptyList()
            val capabilities = manager.getNetworkCapabilities(active) ?: return emptyList()
            if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                return emptyList()
            }
            // This is a snapshot for a single retry. Connections still obey Android's network policy.
            manager.allNetworks.filter { network ->
                val candidate = manager.getNetworkCapabilities(network)
                candidate != null &&
                    candidate.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    candidate.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                    candidate.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                    candidate.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
            }
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    private fun request(initial: URI, timeoutMillis: Int, network: Network?): Response {
        var target = initial
        repeat(6) {
            val url = URI.create(target.toASCIIString()).toURL()
            val connection = (network?.openConnection(url) ?: url.openConnection()) as HttpsURLConnection
            try {
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = timeoutMillis
                connection.readTimeout = timeoutMillis
                connection.setRequestProperty("User-Agent", USER_AGENT)

                val status = connection.responseCode
                if (status in REDIRECT_CODES) {
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("HTTP $status without redirect location")
                    target = validateScheduleUrl(location, target)
                } else {
                    if (status !in 200..299) {
                        throw IOException("HTTP $status from ${target.host}")
                    }
                    val bytes = connection.inputStream.use { it.readBytes() }
                    return Response(bytes, contentCharset(connection.contentType), target)
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many schedule redirects at ${initial.host}")
    }

    private fun contentCharset(contentType: String?): Charset? =
        contentType?.let { CHARSET.find(it)?.groupValues?.get(1) }
            ?.let { runCatching { Charset.forName(it) }.getOrNull() }

    private data class Response(val bytes: ByteArray, val charset: Charset?, val url: URI)

    companion object {
        private const val TAG = "ScheduleHttp"
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) " +
            "AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36"
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        private val CHARSET = Regex("""charset\s*=\s*["']?([^\s;"']+)""", RegexOption.IGNORE_CASE)
        private val UMMA = setOf("umma.ru", "moscow.umma.ru", "relay.umma.ru")

        internal fun validateScheduleUrl(value: String, previous: URI? = null): URI {
            val target = try {
                val candidate = URI(value)
                previous?.resolve(candidate) ?: candidate
            } catch (e: IllegalArgumentException) {
                throw IOException("Invalid prayer schedule URL", e)
            } catch (e: java.net.URISyntaxException) {
                throw IOException("Invalid prayer schedule URL", e)
            }
            val host = target.host?.lowercase(Locale.ROOT)
            val path = target.path.orEmpty()
            val provider = when (host) {
                in UMMA -> "umma.ru"
                "cdum.ru", "govzalla.com", "api.dumrb.com" -> host
                else -> null
            }
            val schedulePath = when (provider) {
                "umma.ru" -> path == "/api/v2/content/time-schedule" ||
                    path.startsWith("/raspisanie-namaza/")
                "cdum.ru" -> path.startsWith("/time-namaz/")
                "govzalla.com" -> path.trimEnd('/') == "/ламазан-хенаш-время-молитв"
                "api.dumrb.com" -> path == "/Prayer/GetByCity"
                else -> false
            }
            val previousHost = previous?.host?.lowercase(Locale.ROOT)
            val sameProvider = previous == null || previousHost == host ||
                (previousHost in UMMA && host in UMMA)
            if (target.scheme != "https" || target.rawUserInfo != null ||
                target.port !in setOf(-1, 443) || target.rawFragment != null ||
                path.split('/').any { it == "." || it == ".." } ||
                !schedulePath || !sameProvider
            ) {
                throw IOException("URL is outside the permitted prayer schedule endpoints")
            }
            return target
        }
    }
}
