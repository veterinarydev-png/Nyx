package com.nyx.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class NyxSticker(
    val id: String,
    val emoji: String,
    val label: String,
    val pack: String,
    val openMojiCode: String? = null,
    val keywords: List<String> = emptyList(),
)

object StickerCatalog {
    private fun om(code: String, emoji: String, label: String, pack: String, vararg words: String) =
        NyxSticker("openmoji_$code", emoji, label, pack, code, words.toList())

    private val classicPacks = listOf(
        "مشاعر" to listOf(
            NyxSticker("happy","😄","مبسوط","مشاعر"), NyxSticker("love","🥰","حب","مشاعر"),
            NyxSticker("laugh","😂","ضحك","مشاعر"), NyxSticker("cry","😭","زعلان","مشاعر"),
            NyxSticker("angry","😤","متضايق","مشاعر"), NyxSticker("wow","🤩","مبهور","مشاعر"),
            NyxSticker("shy","😊","مكسوف","مشاعر"), NyxSticker("cool","😎","جامد","مشاعر"),
            NyxSticker("thinking","🤔","بفكر","مشاعر"), NyxSticker("sleep","😴","نعسان","مشاعر"),
            NyxSticker("kiss","😘","بوسة","مشاعر"), NyxSticker("heart","💖","قلب","مشاعر")
        ),
        "حيوانات" to listOf(
            NyxSticker("cat","🐱","قطة","حيوانات"), NyxSticker("dog","🐶","كلب","حيوانات"),
            NyxSticker("fox","🦊","ثعلب","حيوانات"), NyxSticker("lion","🦁","أسد","حيوانات"),
            NyxSticker("panda","🐼","باندا","حيوانات"), NyxSticker("rabbit","🐰","أرنب","حيوانات"),
            NyxSticker("bear","🐻","دب","حيوانات"), NyxSticker("monkey","🐵","قرد","حيوانات"),
            NyxSticker("horse","🐴","حصان","حيوانات"), NyxSticker("owl","🦉","بومة","حيوانات"),
            NyxSticker("penguin","🐧","بطريق","حيوانات"), NyxSticker("turtle","🐢","سلحفاة","حيوانات")
        ),
        "تفاعل" to listOf(
            NyxSticker("like","👍","تمام","تفاعل"), NyxSticker("clap","👏","برافو","تفاعل"),
            NyxSticker("fire","🔥","جامد","تفاعل"), NyxSticker("party","🎉","مبروك","تفاعل"),
            NyxSticker("pray","🙏","يارب","تفاعل"), NyxSticker("ok","👌","ماشي","تفاعل"),
            NyxSticker("no","🙅","لأ","تفاعل"), NyxSticker("yes","🙆","أيوه","تفاعل"),
            NyxSticker("muscle","💪","قوة","تفاعل"), NyxSticker("star","🌟","ممتاز","تفاعل"),
            NyxSticker("rocket","🚀","انطلق","تفاعل"), NyxSticker("coffee","☕","قهوة","تفاعل")
        ),
        "يومي" to listOf(
            NyxSticker("hello","👋","أهلاً","يومي"), NyxSticker("bye","🙌","سلام","يومي"),
            NyxSticker("food","🍕","أكل","يومي"), NyxSticker("gift","🎁","هدية","يومي"),
            NyxSticker("sun","☀️","صباح","يومي"), NyxSticker("moon","🌙","ليل","يومي"),
            NyxSticker("music","🎶","مزيكا","يومي"), NyxSticker("game","🎮","لعب","يومي"),
            NyxSticker("flower","🌺","وردة","يومي"), NyxSticker("rain","🌧️","مطر","يومي"),
            NyxSticker("crown","👑","ملك","يومي"), NyxSticker("sparkles","✨","لمعة","يومي")
        )
    )

    private val openMojiPacks = listOf(
        "OpenMoji · وجوه" to listOf(
            om("1F600","😀","ابتسامة عريضة","OpenMoji · وجوه","grin","smile","happy"),
            om("1F603","😃","فرحة","OpenMoji · وجوه","smile","happy","joy"),
            om("1F604","😄","ضحكة","OpenMoji · وجوه","laugh","smile"),
            om("1F601","😁","ابتسامة بأسنان","OpenMoji · وجوه","grin","teeth"),
            om("1F602","😂","ضحك لحد الدموع","OpenMoji · وجوه","lol","tears","laugh"),
            om("1F60A","😊","ابتسامة هادية","OpenMoji · وجوه","blush","smile"),
            om("1F60D","😍","عيون قلوب","OpenMoji · وجوه","heart eyes","love"),
            om("1F618","😘","قبلة","OpenMoji · وجوه","kiss","love"),
            om("1F970","🥰","وش مليان حب","OpenMoji · وجوه","hearts","love"),
            om("1F929","🤩","مبهور","OpenMoji · وجوه","star struck","wow"),
            om("1F914","🤔","تفكير","OpenMoji · وجوه","thinking","hmm"),
            om("1F928","🤨","شك واستغراب","OpenMoji · وجوه","suspicious","question"),
            om("1F62D","😭","عيط شديد","OpenMoji · وجوه","cry","sad"),
            om("1F622","😢","حزين","OpenMoji · وجوه","sad","tear"),
            om("1F621","😡","غضبان","OpenMoji · وجوه","angry","mad"),
            om("1F620","😠","متضايق","OpenMoji · وجوه","annoyed","anger"),
            om("1F92F","🤯","عقلي طار","OpenMoji · وجوه","mind blown","shock"),
            om("1F633","😳","مكسوف ومصدوم","OpenMoji · وجوه","flushed","surprise"),
            om("1F634","😴","نايم","OpenMoji · وجوه","sleep","tired"),
            om("1F60E","😎","نظارة شمس","OpenMoji · وجوه","cool","sunglasses"),
            om("1F643","🙃","مقلوب","OpenMoji · وجوه","upside down","silly"),
            om("1F644","🙄","بيقلب عينه","OpenMoji · وجوه","eye roll","whatever")
        ),
        "OpenMoji · حيوانات" to listOf(
            om("1F431","🐱","قطة","OpenMoji · حيوانات","cat","kitten"),
            om("1F436","🐶","كلب","OpenMoji · حيوانات","dog","puppy"),
            om("1F98A","🦊","ثعلب","OpenMoji · حيوانات","fox"),
            om("1F981","🦁","أسد","OpenMoji · حيوانات","lion"),
            om("1F43C","🐼","باندا","OpenMoji · حيوانات","panda"),
            om("1F430","🐰","أرنب","OpenMoji · حيوانات","rabbit","bunny"),
            om("1F43B","🐻","دب","OpenMoji · حيوانات","bear"),
            om("1F434","🐴","حصان","OpenMoji · حيوانات","horse"),
            om("1F989","🦉","بومة","OpenMoji · حيوانات","owl"),
            om("1F422","🐢","سلحفاة","OpenMoji · حيوانات","turtle"),
            om("1F98B","🦋","فراشة","OpenMoji · حيوانات","butterfly"),
            om("1F41D","🐝","نحلة","OpenMoji · حيوانات","bee","honey"),
            om("1F40D","🐍","ثعبان","OpenMoji · حيوانات","snake"),
            om("1F42C","🐬","دولفين","OpenMoji · حيوانات","dolphin"),
            om("1F42F","🐯","نمر","OpenMoji · حيوانات","tiger"),
            om("1F438","🐸","ضفدع","OpenMoji · حيوانات","frog"),
            om("1F98D","🦍","غوريلا","OpenMoji · حيوانات","gorilla"),
            om("1F40E","🐎","حصان بيجري","OpenMoji · حيوانات","horse","racing")
        ),
        "OpenMoji · تفاعل" to listOf(
            om("1F44F","👏","تصفيق","OpenMoji · تفاعل","clap","bravo"),
            om("1F44D","👍","موافق","OpenMoji · تفاعل","thumbs up","like"),
            om("1F44E","👎","مش موافق","OpenMoji · تفاعل","thumbs down","dislike"),
            om("1F44B","👋","باي","OpenMoji · تفاعل","wave","hello"),
            om("1F91D","🤝","اتفاق","OpenMoji · تفاعل","handshake","deal"),
            om("1F4AA","💪","قوة","OpenMoji · تفاعل","muscle","strong"),
            om("1F64C","🙌","فرحة","OpenMoji · تفاعل","celebration","hands"),
            om("1F64F","🙏","شكراً / يارب","OpenMoji · تفاعل","pray","thanks"),
            om("1F525","🔥","نار","OpenMoji · تفاعل","fire","hot"),
            om("1F389","🎉","احتفال","OpenMoji · تفاعل","party","celebrate"),
            om("2728","✨","لمعة","OpenMoji · تفاعل","sparkles","magic"),
            om("2B50","⭐","نجمة","OpenMoji · تفاعل","star","favorite"),
            om("1F680","🚀","انطلاق","OpenMoji · تفاعل","rocket","launch"),
            om("1F3C6","🏆","كأس","OpenMoji · تفاعل","trophy","winner"),
            om("1F3AF","🎯","هدف","OpenMoji · تفاعل","target","focus")
        ),
        "OpenMoji · أكل وطبيعة" to listOf(
            om("1F338","🌸","زهر كرز","OpenMoji · أكل وطبيعة","flower","cherry blossom"),
            om("1F33B","🌻","عباد الشمس","OpenMoji · أكل وطبيعة","sunflower","flower"),
            om("1F337","🌷","توليب","OpenMoji · أكل وطبيعة","tulip","flower"),
            om("1F340","🍀","حظ سعيد","OpenMoji · أكل وطبيعة","clover","luck"),
            om("1F347","🍇","عنب","OpenMoji · أكل وطبيعة","grapes","fruit"),
            om("1F349","🍉","بطيخ","OpenMoji · أكل وطبيعة","watermelon","fruit"),
            om("1F34E","🍎","تفاحة","OpenMoji · أكل وطبيعة","apple","fruit"),
            om("1F355","🍕","بيتزا","OpenMoji · أكل وطبيعة","pizza","food"),
            om("1F354","🍔","برجر","OpenMoji · أكل وطبيعة","burger","food"),
            om("1F35F","🍟","بطاطس","OpenMoji · أكل وطبيعة","fries","food"),
            om("1F370","🍰","كيك","OpenMoji · أكل وطبيعة","cake","dessert"),
            om("1F382","🎂","تورتة عيد ميلاد","OpenMoji · أكل وطبيعة","birthday","cake"),
            om("1F36B","🍫","شوكولاتة","OpenMoji · أكل وطبيعة","chocolate","sweet"),
            om("1F37F","🍿","فشار","OpenMoji · أكل وطبيعة","popcorn","movie"),
            om("1F375","🍵","شاي","OpenMoji · أكل وطبيعة","tea","green tea"),
            om("2615","☕","قهوة","OpenMoji · أكل وطبيعة","coffee","hot drink")
        ),
        "OpenMoji · أشياء" to listOf(
            om("1F4DA","📚","كتب","OpenMoji · أشياء","books","study"),
            om("1F4F1","📱","موبايل","OpenMoji · أشياء","phone","mobile"),
            om("1F3AE","🎮","ألعاب","OpenMoji · أشياء","game","controller"),
            om("1F3B5","🎵","موسيقى","OpenMoji · أشياء","music","note"),
            om("1F3B8","🎸","جيتار","OpenMoji · أشياء","guitar","music"),
            om("1F697","🚗","عربية","OpenMoji · أشياء","car","vehicle"),
            om("1F6B2","🚲","عجلة","OpenMoji · أشياء","bicycle","bike"),
            om("1F3E1","🏡","بيت","OpenMoji · أشياء","house","home"),
            om("1F4BB","💻","لابتوب","OpenMoji · أشياء","laptop","computer"),
            om("1F4A1","💡","فكرة","OpenMoji · أشياء","idea","light bulb"),
            om("1F4E6","📦","صندوق","OpenMoji · أشياء","package","box"),
            om("1F48E","💎","ألماسة","OpenMoji · أشياء","diamond","gem"),
            om("1F451","👑","تاج","OpenMoji · أشياء","crown","king"),
            om("1F6A8","🚨","إنذار","OpenMoji · أشياء","alarm","siren"),
            om("1F9E0","🧠","مخ","OpenMoji · أشياء","brain","smart"),
            om("1F9B4","🦴","عظمة","OpenMoji · أشياء","bone","animal")
        )
    )

    val packs: List<Pair<String, List<NyxSticker>>> = classicPacks + openMojiPacks
    val all: List<NyxSticker> = packs.flatMap { it.second }.distinctBy { it.id }
    val openMoji: List<NyxSticker> = all.filter { it.openMojiCode != null }

    fun encode(sticker: NyxSticker): String = "NYX_STICKER:" + sticker.id
    fun decode(body: String): NyxSticker? {
        if (!body.startsWith("NYX_STICKER:")) return null
        val id = body.substringAfter(':').take(48)
        return all.firstOrNull { it.id == id }
    }
}

private object OpenMojiAssetCache {
    private const val VERSION = "17.0.0"
    private const val MAX_IMAGE_BYTES = 256 * 1024

    fun load(context: Context, code: String, large: Boolean): Bitmap? {
        if (!code.matches(Regex("^[0-9A-F]{4,6}(?:-[0-9A-F]{4,6})*$"))) return null
        val folder = File(context.cacheDir, "nyx-openmoji-$VERSION").apply { mkdirs() }
        val file = File(folder, code + if (large) "-618.png" else "-72.png")
        if (!file.exists() || file.length() !in 1..MAX_IMAGE_BYTES.toLong()) {
            val size = if (large) "618x618" else "72x72"
            val endpoint = "https://raw.githubusercontent.com/hfg-gmuend/openmoji/$VERSION/color/$size/$code.png"
            val temp = File(folder, file.name + ".tmp")
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 5000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "Nyx-Android")
                    setRequestProperty("Accept", "image/png")
                }
                connection.connect()
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
                val length = connection.contentLengthLong
                if (length > MAX_IMAGE_BYTES) return null
                val bytes = connection.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_IMAGE_BYTES) return null
                        output.write(buffer, 0, read)
                    }
                    output.toByteArray()
                }
                if (bytes.isEmpty()) return null
                temp.writeBytes(bytes)
                if (!temp.renameTo(file)) {
                    temp.delete()
                    return null
                }
            } catch (_: Exception) {
                temp.delete()
                return null
            } finally {
                connection?.disconnect()
            }
        }
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }
}

@Composable
fun OpenMojiStickerImage(sticker: NyxSticker, modifier: Modifier = Modifier, large: Boolean = false) {
    val context = LocalContext.current
    val code = sticker.openMojiCode
    if (code == null) {
        Text(sticker.emoji, fontSize = 34.sp, modifier = modifier)
        return
    }
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = code, key2 = large) {
        value = withContext(Dispatchers.IO) { OpenMojiAssetCache.load(context, code, large) }
    }
    val image = bitmap
    if (image != null) {
        Image(bitmap = image.asImageBitmap(), contentDescription = sticker.label, modifier = modifier)
    } else {
        Text(sticker.emoji, fontSize = 34.sp, modifier = modifier)
    }
}

private fun rememberStickerIds(context: Context, key: String): List<String> =
    context.getSharedPreferences("nyx_stickers", Context.MODE_PRIVATE)
        .getString(key, "")
        .orEmpty()
        .split('|')
        .filter { it.isNotBlank() }
        .distinct()

@Composable
fun StickerPickerDialog(onDismiss: () -> Unit, onSelected: (NyxSticker) -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("nyx_stickers", Context.MODE_PRIVATE) }
    var selectedPack by rememberSaveable { mutableStateOf("الكل") }
    var query by rememberSaveable { mutableStateOf("") }
    val favorites = remember(preferences) {
        mutableStateListOf<String>().apply { addAll(rememberStickerIds(context, "favorites")) }
    }
    val recent = remember(preferences) {
        mutableStateListOf<String>().apply { addAll(rememberStickerIds(context, "recent")) }
    }
    val favoriteSnapshot = favorites.toList()
    val recentSnapshot = recent.toList()
    val normalizedQuery = query.trim().lowercase()
    val pool = when (selectedPack) {
        "الكل" -> StickerCatalog.all
        "المفضلة" -> favoriteSnapshot.mapNotNull { id -> StickerCatalog.all.firstOrNull { it.id == id } }
        "الأخيرة" -> recentSnapshot.mapNotNull { id -> StickerCatalog.all.firstOrNull { it.id == id } }
        else -> StickerCatalog.packs.firstOrNull { it.first == selectedPack }?.second.orEmpty()
    }
    val filtered = if (normalizedQuery.isBlank()) pool else pool.filter { sticker ->
        sticker.label.lowercase().contains(normalizedQuery) ||
            sticker.pack.lowercase().contains(normalizedQuery) ||
            sticker.id.lowercase().contains(normalizedQuery) ||
            sticker.keywords.any { it.lowercase().contains(normalizedQuery) }
    }

    fun toggleFavorite(sticker: NyxSticker) {
        if (favorites.contains(sticker.id)) favorites.remove(sticker.id) else favorites.add(0, sticker.id)
        preferences.edit().putString("favorites", favorites.joinToString("|")).apply()
    }

    fun rememberUsed(sticker: NyxSticker) {
        recent.remove(sticker.id)
        recent.add(0, sticker.id)
        while (recent.size > 30) recent.removeAt(recent.lastIndex)
        preferences.edit().putString("recent", recent.joinToString("|")).apply()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("استيكرات Nyx") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(60) },
                    label = { Text("ابحث بالاسم أو المعنى") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val tabs = listOf("الكل", "المفضلة", "الأخيرة") + StickerCatalog.packs.map { it.first }
                    tabs.forEach { name ->
                        TextButton(onClick = { selectedPack = name }) {
                            Text(
                                name,
                                color = if (name == selectedPack) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    Text("مفيش استيكرات مطابقة. جرّب كلمة تانية أو أضف استيكر للمفضلة.")
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(76.dp),
                        modifier = Modifier.height(330.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(filtered, key = { it.id }) { sticker ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = MaterialTheme.shapes.large,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                    modifier = Modifier.padding(4.dp),
                                ) {
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
                                        Text(
                                            if (favorites.contains(sticker.id)) "★" else "☆",
                                            color = if (favorites.contains(sticker.id)) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.clickable { toggleFavorite(sticker) }.padding(horizontal = 5.dp),
                                        )
                                    }
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            rememberUsed(sticker)
                                            onSelected(sticker)
                                        },
                                    ) {
                                        OpenMojiStickerImage(sticker, Modifier.size(42.dp))
                                        Text(
                                            sticker.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    "OpenMoji 17.0 · CC BY-SA 4.0 · صور GitHub تُحمّل عند الحاجة؛ لا نرسل بيانات المحادثة.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
    )
}
