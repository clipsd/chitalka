// Places.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A view of a country: the cover of a book that has no picture of its own. [top]: the line, out of 800, where the land begins; the letters lie above it. [dark]: the sky is light, the letters are dark. */
class Place(val code: String, val name: String, @param:DrawableRes val pic: Int, val top: Int, val dark: Boolean = false)

/** The order is the order of the covers: neighbours differ in colour. */
val PLACES = listOf(
    Place("portugaliya", "Португалия", R.drawable.place_portugaliya, 233),
    Place("kipr", "Кипр", R.drawable.place_kipr, 258, true),
    Place("rumyniya", "Румыния", R.drawable.place_rumyniya, 234),
    Place("turciya", "Турция", R.drawable.place_turciya, 293),
    Place("chehiya", "Чехия", R.drawable.place_chehiya, 165, true),
    Place("litva", "Литва", R.drawable.place_litva, 255),
    Place("tailand", "Таиланд", R.drawable.place_tailand, 139),
    Place("daniya", "Дания", R.drawable.place_daniya, 206),
    Place("vatikan", "Ватикан", R.drawable.place_vatikan, 258),
    Place("monako", "Монако", R.drawable.place_monako, 171),
    Place("kitay", "Китай", R.drawable.place_kitay, 278),
    Place("norvegiya", "Норвегия", R.drawable.place_norvegiya, 258),
    Place("slovakiya", "Словакия", R.drawable.place_slovakiya, 248),
    Place("niderlandy", "Нидерланды", R.drawable.place_niderlandy, 257),
    Place("belgiya", "Бельгия", R.drawable.place_belgiya, 208),
    Place("germaniya", "Германия", R.drawable.place_germaniya, 243),
    Place("gruziya", "Грузия", R.drawable.place_gruziya, 153),
    Place("vengriya", "Венгрия", R.drawable.place_vengriya, 211),
    Place("albaniya", "Албания", R.drawable.place_albaniya, 199),
    Place("avstriya", "Австрия", R.drawable.place_avstriya, 189),
    Place("koreya", "Южная Корея", R.drawable.place_koreya, 257),
    Place("sloveniya", "Словения", R.drawable.place_sloveniya, 272),
    Place("ispaniya", "Испания", R.drawable.place_ispaniya, 143),
    Place("rossiya", "Россия", R.drawable.place_rossiya, 292),
    Place("estoniya", "Эстония", R.drawable.place_estoniya, 180),
    Place("oman", "Оман", R.drawable.place_oman, 330),
    Place("makedoniya", "Северная Македония", R.drawable.place_makedoniya, 216),
    Place("franciya", "Франция", R.drawable.place_franciya, 160),
    Place("bolgariya", "Болгария", R.drawable.place_bolgariya, 245),
    Place("serbiya", "Сербия", R.drawable.place_serbiya, 295),
    Place("uzbekistan", "Узбекистан", R.drawable.place_uzbekistan, 257),
    Place("malta", "Мальта", R.drawable.place_malta, 186),
    Place("italiya", "Италия", R.drawable.place_italiya, 177),
    Place("horvatiya", "Хорватия", R.drawable.place_horvatiya, 287),
    Place("chernogoriya", "Черногория", R.drawable.place_chernogoriya, 267),
    Place("belarus", "Беларусь", R.drawable.place_belarus, 269),
    Place("greciya", "Греция", R.drawable.place_greciya, 128),
    Place("bosniya", "Босния и Герцеговина", R.drawable.place_bosniya, 289),
    Place("latviya", "Латвия", R.drawable.place_latviya, 119),
    Place("shveciya", "Швеция", R.drawable.place_shveciya, 167),
    Place("andorra", "Андорра", R.drawable.place_andorra, 297),
    Place("shveycariya", "Швейцария", R.drawable.place_shveycariya, 162),
    Place("polsha", "Польша", R.drawable.place_polsha, 215),
)

/** Who gets a card. */
enum class Cards(val title: String, val note: String) {
    MISSING("Книгам без обложки", "У книг со своей картинкой всё остаётся как было"),
    ALL("Всем книгам", "Карточка страны вместо картинки из файла"),
    NONE("Не надо", "Книги без обложки получат простой рисунок")
}

/** A card without a book: the view and the name of the country. */
@Composable
fun PlaceCard(p: Place, modifier: Modifier = Modifier, chosen: Boolean = false, onClick: (() -> Unit)? = null) {
    val pic by produceState<ImageBitmap?>(null, p) { value = withContext(Dispatchers.IO) { runCatching { Cover.view(p, 360).asImageBitmap() }.getOrNull() } }
    val shape = RoundedCornerShape(12.dp)
    Box(modifier.aspectRatio(1f).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh).then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
        .then(if (chosen) Modifier.border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), shape) else Modifier)) {
        pic?.let { Image(it, null, Modifier.fillMaxSize()) }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000)))).padding(10.dp, 26.dp, 8.dp, 8.dp)) {
            Text(p.name, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 2)
        }
    }
}

@Composable
fun PlacesScreen(back: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = back)
    Scaffold(topBar = { TopAppBar({ Text("Карточки стран") }, navigationIcon = { IconButton(back) { Ic(R.drawable.ic_arrow_back, "Назад") } }) }) { pad ->
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.padding(pad), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            item("who", { GridItemSpan(maxLineSpan) }) {
                Column {
                    Box(Modifier.clip(MaterialTheme.shapes.large)) { Choice("Кому давать карточку", Cards.entries, Prefs.cards, { it.title }, { it.note }) { Prefs.cards = it; Cover.renew() } }
                    Text("Другую страну для книги выберите на полке: три точки рядом с книгой, «Карточка страны».", Modifier.padding(6.dp, 10.dp, 6.dp, 0.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(plural(PLACES.size, "страна", "страны", "стран"), Modifier.padding(start = 6.dp, top = 22.dp), style = MaterialTheme.typography.titleLarge)
                }
            }
            items(PLACES, { it.code }) { PlaceCard(it) }
        }
    }
}

/** All the cards: the one under the finger becomes the cover of [b]. */
@Composable
fun CountrySheet(b: Book, close: () -> Unit) = Sheet("Карточка страны", close) {
    val now = remember(b.id) { Cover.place(b) }
    LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.weight(1f, false), contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(PLACES, { it.code }) { p -> PlaceCard(p, chosen = p == now) { Cover.setPlace(b, p); close() } }
    }
}
