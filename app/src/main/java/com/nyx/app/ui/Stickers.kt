package com.nyx.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class NyxSticker(val id: String, val emoji: String, val label: String, val pack: String)

object StickerCatalog {
    val packs = listOf(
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
    val all = packs.flatMap { it.second }
    fun encode(sticker: NyxSticker) = "NYX_STICKER:" + sticker.id
    fun decode(body: String): NyxSticker? =
        if (!body.startsWith("NYX_STICKER:")) null
        else all.firstOrNull { it.id == body.substringAfter(':').take(40) }
}

@Composable
fun StickerPickerDialog(onDismiss: () -> Unit, onSelected: (NyxSticker) -> Unit) {
    var selectedPack by rememberSaveable { mutableStateOf(StickerCatalog.packs.first().first) }
    val stickers = StickerCatalog.packs.firstOrNull { it.first == selectedPack }?.second.orEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("استيكرات Nyx") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    StickerCatalog.packs.forEach { (name, _) ->
                        TextButton(onClick = { selectedPack = name }) {
                            Text(name, color = if (name == selectedPack) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                LazyVerticalGrid(columns = GridCells.Fixed(4), modifier = Modifier.height(300.dp)) {
                    items(stickers, key = { it.id }) { sticker ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier.padding(4.dp).clickable { onSelected(sticker) },
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(8.dp)) {
                                Text(sticker.emoji, fontSize = 34.sp)
                                Text(sticker.label, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
    )
}
