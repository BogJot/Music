package dev.bogjot.music.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import dev.bogjot.music.sources.api.HttpProfile
import java.util.concurrent.atomic.AtomicInteger

/**
 * Применяет [HttpProfile] к каждому запросу за звуком: заголовки, POST, номер запроса.
 * Сам профиль задаёт модуль источника — плеер не знает подробностей YouTube.
 */
@OptIn(UnstableApi::class)
internal class HttpProfileResolver(private val profile: HttpProfile) : ResolvingDataSource.Resolver {

    private val requestNumber = AtomicInteger(0)

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri
        val prefix = profile.urlPathPrefix
        if (prefix != null && uri.path?.startsWith(prefix) != true) return dataSpec

        val builder = dataSpec.buildUpon()

        profile.requestNumberParam?.let { param ->
            if (uri.getQueryParameter(param) == null) {
                builder.setUri(
                    uri.buildUpon()
                        .appendQueryParameter(param, requestNumber.getAndIncrement().toString())
                        .build(),
                )
            }
        }
        if (profile.headers.isNotEmpty()) {
            builder.setHttpRequestHeaders(dataSpec.httpRequestHeaders + profile.headers)
        }
        profile.postBody?.let { body ->
            builder.setHttpMethod(DataSpec.HTTP_METHOD_POST).setHttpBody(body)
        }
        return builder.build()
    }
}
