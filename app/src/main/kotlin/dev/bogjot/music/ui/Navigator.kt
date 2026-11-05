package dev.bogjot.music.ui

import androidx.compose.runtime.staticCompositionLocalOf
import dev.bogjot.music.sources.api.CatalogItem

/** Переходы на страницы каталога из любого места (меню треков, плеер, поиск). */
class Navigator(
    /** Страница исполнителя: по id канала или (если id нет) по имени. */
    val openArtist: (id: String?, name: String) -> Unit,
    /** Альбом или плейлист из каталога YouTube Music. */
    val openCollection: (CatalogItem) -> Unit,
)

val LocalNavigator = staticCompositionLocalOf { Navigator({ _, _ -> }, {}) }
