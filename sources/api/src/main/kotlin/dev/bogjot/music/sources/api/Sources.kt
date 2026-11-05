package dev.bogjot.music.sources.api

import java.io.IOException

/**
 * Получает прямую ссылку на аудио. Сейчас реализация одна — через NewPipeExtractor.
 * Если она сломается, можно добавить вторую, не трогая плеер и интерфейс.
 */
interface StreamResolver {
    /** Похоже ли [input] (ссылка или ID) на то, что этот резолвер умеет играть. */
    fun canResolve(input: String): Boolean

    /** Получает метаданные и ссылку на аудио. Бросает [SourceException]. */
    suspend fun resolve(input: String): ResolvedStream

    /** Забыть закэшированную ссылку (например, когда сервер ответил 403 — ссылка протухла). */
    fun invalidate(input: String)
}

/** Метаданные трека по ссылке или ID. */
interface MetadataProvider {
    suspend fun getTrack(input: String): RemoteTrack
}

/** Понятные ошибки источников. Наследуется от IOException, чтобы плеер воспринимал их как ошибку загрузки. */
sealed class SourceException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    /** Не распознали ссылку. */
    class Unsupported(input: String) :
        SourceException("Не понимаю эту ссылку: $input")

    /** Нет сети или сервер не ответил. */
    class Network(cause: Throwable) :
        SourceException("Проблема с сетью: ${cause.message ?: cause.javaClass.simpleName}", cause)

    /** Сервис просит подтвердить, что вы не робот, или ограничил частоту запросов. */
    class RateLimited(cause: Throwable) :
        SourceException("Сервис временно ограничил запросы (просит капчу). Попробуйте позже или через другую сеть.", cause)

    /** Трек недоступен: удалён, приватный, 18+, недоступен в регионе и т.п. */
    class Unavailable(reason: String, cause: Throwable? = null) :
        SourceException("Трек недоступен: $reason", cause)

    /** Нужен вход в аккаунт (или вход устарел). Сообщение показывается как есть. */
    class Account(reason: String, cause: Throwable? = null) :
        SourceException(reason, cause)

    /** Экстрактор не смог разобрать ответ сервиса — скорее всего, сервис что-то поменял. */
    class ExtractorBroken(detail: String, cause: Throwable? = null) :
        SourceException("Экстрактор не справился (возможно, YouTube что-то поменял): $detail", cause)
}
