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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nyx.app.data.Prefs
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
    val keywords: String = "",
    val isSticker: Boolean = true,
    val openMojiCode: String? = null,
)

object StickerCatalog {
    private fun om(code: String, emoji: String, label: String, pack: String, vararg words: String) =
        NyxSticker(id = "openmoji_" + code, emoji = emoji, label = label, pack = pack,
            keywords = words.joinToString(" "), isSticker = true, openMojiCode = code)

    private fun pack(name: String, raw: String): List<NyxSticker> =
        raw.trim().split("|").mapNotNull { entry ->
            val fields = entry.trim().split("~", limit = 4)
            if (fields.size < 3) null else NyxSticker(
                id = fields[0], emoji = fields[1], label = fields[2], pack = name,
                keywords = fields.getOrElse(3) { "" },
            )
        }

    // Keep original IDs stable so existing sticker messages continue to render.
    private val classicPacks: List<Pair<String, List<NyxSticker>>> = listOf(
        "مشاعر" to pack("مشاعر", """
            happy~😄~مبسوط~فرح سعيد ابتسامة happy smile
            |love~🥰~حب~عشق حنان love heart
            |laugh~😂~ضحك~قهقهة funny laugh
            |cry~😭~زعلان~حزين دموع sad cry
            |angry~😤~متضايق~غضبان غضب angry mad
            |wow~🤩~مبهور~مندهش انبهار wow amazed
            |shy~😊~مكسوف~خجل خجول shy
            |cool~😎~جامد~رائع cool sunglasses
            |thinking~🤔~بفكر~تفكير محتار think
            |sleep~😴~نعسان~نوم sleepy
            |kiss~😘~بوسة~قبلة kiss
            |heart~💖~قلب~قلوب حب heart
            |grin~😁~ابتسامة عريضة~سعادة grin
            |blush~☺️~كسوف~احمرار خجل blush
            |sweat~😅~محرج~توتر عرق awkward
            |rolling~🤣~ميت من الضحك~ضحك rolling
        """),
        "حيوانات" to pack("حيوانات", """
            cat~🐱~قطة~قطط cat
            |dog~🐶~كلب~كلاب dog
            |fox~🦊~ثعلب~fox
            |lion~🦁~أسد~lion
            |panda~🐼~باندا~panda
            |rabbit~🐰~أرنب~rabbit
            |bear~🐻~دب~bear
            |monkey~🐵~قرد~monkey
            |horse~🐴~حصان~horse
            |owl~🦉~بومة~owl
            |penguin~🐧~بطريق~penguin
            |turtle~🐢~سلحفاة~turtle
            |elephant~🐘~فيل~elephant
            |giraffe~🦒~زرافة~giraffe
            |dolphin~🐬~دولفين~dolphin
            |butterfly~🦋~فراشة~butterfly
        """),
        "تفاعل" to pack("تفاعل", """
            like~👍~تمام~موافقة إعجاب like
            |clap~👏~برافو~تصفيق clap
            |fire~🔥~جامد~نار رائع fire
            |party~🎉~مبروك~حفلة نجاح celebrate
            |pray~🙏~يارب~دعاء رجاء pray
            |ok~👌~ماشي~تمام ok
            |no~🙅~لأ~رفض no
            |yes~🙆~أيوه~موافق yes
            |muscle~💪~قوة~قوي muscle
            |star~🌟~ممتاز~نجمة star
            |rocket~🚀~انطلق~صاروخ rocket
            |coffee~☕~قهوة~coffee
            |peace~✌️~سلام~نصر peace
            |wave~👋~أهلاً~تحية hello
            |fist~✊~اتفقنا~قبضة fist
            |check~✅~صح~صحيح موافق check
        """),
        "يومي" to pack("يومي", """
            hello~👋~أهلاً~تحية hello
            |bye~🙌~سلام~وداع bye
            |food~🍕~أكل~بيتزا طعام food
            |gift~🎁~هدية~هدية gift
            |sun~☀️~صباح~شمس sun
            |moon~🌙~ليل~قمر moon
            |music~🎶~مزيكا~موسيقى music
            |game~🎮~لعب~ألعاب game
            |flower~🌺~وردة~زهور flower
            |rain~🌧️~مطر~مطر rain
            |crown~👑~ملك~تاج crown
            |sparkles~✨~لمعة~بريق sparkles
            |calendar~📅~ميعاد~تقويم calendar
            |camera~📸~تصوير~كاميرا camera
            |mail~💌~جواب~رسالة mail
            |phone~📱~موبايل~هاتف phone
        """),
        "قطط وكلاب" to pack("قطط وكلاب", """
            cat_heart~😻~قطة بتحبك~قط حب cat love
            |cat_laugh~😹~قطة بتضحك~قط ضحك cat laugh
            |cat_cry~😿~قطة زعلانة~قط حزين cat sad
            |cat_angry~😾~قطة متعصبة~قط غضبان cat angry
            |paw~🐾~آثار أقدام~مخلب paw
            |dog_face~🐕~كلب~كلاب dog
            |guide_dog~🦮~كلب إرشاد~كلب guide
            |service_dog~🐕‍🦺~كلب خدمة~كلب service
            |poodle~🐩~بودل~كلب poodle
            |wolf~🐺~ذئب~كلب wolf
            |hamster~🐹~هامستر~قارض hamster
            |mouse~🐭~فأر~mouse
            |rat~🐀~جرذ~rat
            |bird~🐦~عصفور~طائر bird
            |parrot~🦜~بغبغان~طائر parrot
            |rabbit_face~🐰~وش أرنب~أرنب bunny
        """),
        "حب ورومانسية" to pack("حب ورومانسية", """
            red_heart~❤️~قلب أحمر~حب قلب red heart
            |orange_heart~🧡~قلب برتقالي~حب orange heart
            |yellow_heart~💛~قلب أصفر~حب yellow heart
            |green_heart~💚~قلب أخضر~حب green heart
            |blue_heart~💙~قلب أزرق~حب blue heart
            |purple_heart~💜~قلب بنفسجي~حب purple heart
            |black_heart~🖤~قلب أسود~حب black heart
            |white_heart~🤍~قلب أبيض~حب white heart
            |broken_heart~💔~قلب مكسور~فراق حزن broken heart
            |two_hearts~💕~قلبين~حب two hearts
            |heart_fire~❤️‍🔥~قلب مشتعل~حب شغف fire heart
            |heart_arrow~💘~سهم الحب~كيوبيد love
            |ring~💍~خاتم~خطوبة زواج ring
            |bouquet~💐~باقة ورد~ورد bouquet
            |rose~🌹~وردة حمراء~ورد rose
            |love_letter~💌~رسالة حب~جواب love letter
        """),
        "طعام ومشروبات" to pack("طعام ومشروبات", """
            apple~🍎~تفاحة~فاكهة apple
            |banana~🍌~موز~فاكهة banana
            |watermelon~🍉~بطيخ~فاكهة watermelon
            |strawberry~🍓~فراولة~فاكهة strawberry
            |grapes~🍇~عنب~فاكهة grapes
            |burger~🍔~برجر~أكل burger
            |fries~🍟~بطاطس~أكل fries
            |sandwich~🥪~ساندوتش~أكل sandwich
            |shawarma~🥙~شاورما~أكل shawarma
            |falafel~🧆~فلافل~طعمية falafel
            |rice~🍚~رز~أكل rice
            |cake~🎂~تورتة~كيك cake
            |cookie~🍪~كوكيز~بسكويت cookie
            |icecream~🍦~آيس كريم~مثلجات ice cream
            |tea~🍵~شاي~مشروب tea
            |juice~🧃~عصير~مشروب juice
        """),
        "احتفالات" to pack("احتفالات", """
            birthday~🎂~عيد ميلاد~تورتة birthday
            |balloons~🎈~بالونات~حفلة balloons
            |confetti~🎊~قصاصات~احتفال confetti
            |fireworks~🎆~ألعاب نارية~احتفال fireworks
            |medal~🏅~ميدالية~فوز medal
            |trophy~🏆~كأس~بطولة فوز trophy
            |medal_gold~🥇~مركز أول~ذهب medal
            |medal_silver~🥈~مركز تاني~فضة medal
            |medal_bronze~🥉~مركز تالت~برونز medal
            |champagne~🍾~احتفال~زجاجة celebrate
            |sparkler~🎇~شرارة~احتفال sparkler
            |ribbon~🎀~شريطة~هدية ribbon
            |christmas~🎄~شجرة احتفال~شجرة christmas
            |jack_o_lantern~🎃~قرع~هالوين halloween
            |party_face~🥳~وش فرحان~احتفال party
            |clinking~🥂~تهنئة~كؤوس cheers
        """),
        "طبيعة وطقس" to pack("طبيعة وطقس", """
            sunny~🌞~شمس مبتسمة~طقس شمس sunny
            |cloud~☁️~سحابة~طقس cloud
            |lightning~⚡~برق~طقس lightning
            |snow~❄️~تلج~شتاء snow
            |rainbow~🌈~قوس قزح~ألوان rainbow
            |wind~🌬️~هواء~رياح wind
            |tornado~🌪️~إعصار~عاصفة tornado
            |earth~🌍~الأرض~كوكب earth
            |tree~🌳~شجرة~طبيعة tree
            |palm~🌴~نخلة~شجرة palm
            |cactus~🌵~صبار~نبات cactus
            |mushroom~🍄~مشروم~فطر mushroom
            |leaf~🍃~ورقة~نبات leaf
            |seedling~🌱~نبتة~زراعة seedling
            |mountain~🏔️~جبل~تسلق mountain
            |ocean~🌊~موجة~بحر ocean
        """),
        "سفر ومغامرة" to pack("سفر ومغامرة", """
            airplane~✈️~طائرة~سفر airplane
            |rocket_trip~🚀~رحلة فضاء~فضاء rocket
            |car~🚗~عربية~سيارة car
            |taxi~🚕~تاكسي~سيارة taxi
            |bus~🚌~أتوبيس~مواصلات bus
            |train~🚆~قطار~سفر train
            |ship~🚢~سفينة~بحر ship
            |bike~🚲~عجلة~دراجة bike
            |scooter~🛵~سكوتر~موتوسيكل scooter
            |tent~⛺~خيمة~تخييم tent
            |compass~🧭~بوصلة~اتجاه compass
            |map~🗺️~خريطة~مكان map
            |beach~🏖️~شاطئ~بحر beach
            |desert~🏜️~صحراء~رمال desert
            |island~🏝️~جزيرة~سفر island
            |passport~🛂~جواز سفر~مطار passport
        """),
        "رياضة وحركة" to pack("رياضة وحركة", """
            football~⚽~كرة قدم~رياضة football
            |basketball~🏀~سلة~رياضة basketball
            |volleyball~🏐~طائرة~رياضة volleyball
            |tennis~🎾~تنس~رياضة tennis
            |baseball~⚾~بيسبول~رياضة baseball
            |rugby~🏉~رجبي~رياضة rugby
            |pool~🎱~بلياردو~لعبة pool
            |pingpong~🏓~تنس طاولة~رياضة table tennis
            |badminton~🏸~ريشة~رياضة badminton
            |boxing~🥊~ملاكمة~رياضة boxing
            |martial~🥋~فنون قتالية~رياضة karate
            |meditation~🧘~استرخاء~يوجا meditation
            |running~🏃~جري~رياضة running
            |swimming~🏊~سباحة~رياضة swimming
            |cycling~🚴~دراجة~رياضة cycling
            |weight~🏋️~جيم~حديد gym
        """),
        "أشياء وتقنية" to pack("أشياء وتقنية", """
            laptop~💻~لاب توب~كمبيوتر laptop
            |desktop~🖥️~كمبيوتر~شاشة desktop
            |keyboard~⌨️~كيبورد~حاسوب keyboard
            |mouse_device~🖱️~ماوس~حاسوب mouse
            |printer~🖨️~طابعة~مكتب printer
            |battery~🔋~بطارية~شحن battery
            |bulb~💡~لمبة~فكرة light
            |flashlight~🔦~كشاف~ضوء flashlight
            |wrench~🔧~مفتاح~تصليح wrench
            |hammer~🔨~مطرقة~أداة hammer
            |gear~⚙️~ترس~إعدادات gear
            |lock~🔒~قفل~أمان lock
            |key~🔑~مفتاح~key
            |bell~🔔~جرس~تنبيه bell
            |alarm~⏰~منبه~وقت alarm
            |headphones~🎧~سماعة~موسيقى headphones
        """),
        "دراسة وعمل" to pack("دراسة وعمل", """
            book~📖~كتاب~قراءة book
            |books~📚~كتب~مذاكرة books
            |pencil~✏️~قلم رصاص~كتابة pencil
            |pen~🖊️~قلم~كتابة pen
            |notebook~📓~كشكول~مذكرة notebook
            |memo~📝~ملاحظات~كتابة notes
            |school~🏫~مدرسة~تعليم school
            |graduation~🎓~تخرج~جامعة graduation
            |microscope~🔬~ميكروسكوب~علم science
            |telescope~🔭~تلسكوب~فضاء telescope
            |test_tube~🧪~أنبوبة اختبار~معمل lab
            |stethoscope~🩺~سماعة طبيب~طب doctor
            |briefcase~💼~شنطة شغل~عمل briefcase
            |chart~📈~رسم بياني~إحصاء chart
            |calculator~🧮~آلة حاسبة~حساب calculator
            |office~🏢~مكتب~شركة office
        """),
        "ألعاب وترفيه" to pack("ألعاب وترفيه", """
            controller~🎮~يد تحكم~ألعاب gaming
            |joystick~🕹️~جويستيك~ألعاب joystick
            |dice~🎲~نرد~لعب dice
            |chess~♟️~شطرنج~لعبة chess
            |cards~🃏~كوتشينة~لعب cards
            |puzzle~🧩~بازل~لغز puzzle
            |target~🎯~هدف~تصويب target
            |bowling~🎳~بولينج~لعبة bowling
            |guitar~🎸~جيتار~موسيقى guitar
            |piano~🎹~بيانو~موسيقى piano
            |microphone~🎤~ميكروفون~غناء microphone
            |headset~🎧~هيدفون~صوت headset
            |movie~🎬~فيلم~سينما movie
            |tv~📺~تلفزيون~شاشة tv
            |book_open~📖~قراءة~كتاب reading
            |magic~🪄~سحر~خدعة magic
        """),
        "رموز وإشارات" to pack("رموز وإشارات", """
            check_mark~✔️~صح~علامة صح check
            |cross_mark~❌~غلط~علامة خطأ cross
            |question~❓~سؤال~استفهام question
            |exclamation~❗~مهم~تعجب important
            |warning~⚠️~تحذير~خطر warning
            |prohibited~🚫~ممنوع~حظر prohibited
            |recycle~♻️~إعادة تدوير~بيئة recycle
            |infinity~♾️~مالانهاية~رمز infinity
            |peace_sign~☮️~سلام~رمز peace
            |yin_yang~☯️~يين يانغ~رمز yin
            |heart_exclaim~❣️~قلب وتعجب~حب heart
            |z_z~💤~نوم~نعاس sleep
            |speech~💬~كلام~محادثة chat
            |thought~💭~تفكير~فكرة thought
            |hundred~💯~مية في المية~ممتاز 100
            |new~🆕~جديد~حديث new
        """),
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

    // Unicode emoji are sent as ordinary message text; they are not encoded as stickers.
    val emojis: List<NyxSticker> = pack("إيموجي", """
        u_grin~😀~مبتسم~ابتسامة smile grin
        |u_smile~😃~فرحان~سعيد happy
        |u_laugh~😆~بيضحك~ضحك laugh
        |u_rofl~🤣~بيضحك قوي~ضحك rolling
        |u_wink~😉~غمزة~عين wink
        |u_kiss~😘~بوسة~قبلة kiss
        |u_blush~😊~خجول~مكسوف shy
        |u_love~😍~عيون قلب~حب love
        |u_star~🤩~عيون نجوم~انبهار wow
        |u_think~🤔~محتار~تفكير think
        |u_shh~🤫~اسكت~هدوء quiet
        |u_shrug~🤷~مش عارف~حيرة shrug
        |u_cry~😢~عيط~حزن sad
        |u_sob~😭~بعيط~دموع cry
        |u_angry~😠~غضبان~عصبية angry
        |u_rage~🤬~متنرفز~غضب mad
        |u_sick~🤢~قرفان~تعب sick
        |u_scream~😱~مصدوم~صدمة scream
        |u_cold~🥶~بردان~سقعة cold
        |u_hot~🥵~حران~حر hot
        |u_nerd~🤓~نيرد~نظارة nerd
        |u_sunglasses~😎~رايق~نظارة cool
        |u_party~🥳~فرحان~حفلة party
        |u_sleep~😴~نعسان~نوم sleep
        |u_mask~😷~كمامة~صحة mask
        |u_monocle~🧐~بيفحص~تركيز monocle
        |u_salute~🫡~تحية~احترام salute
        |u_melting~🫠~سايح~حرارة melting
        |u_heart~❤️~قلب~حب heart
        |u_heart_blue~💙~قلب أزرق~حب blue
        |u_broken~💔~قلب مكسور~حزن broken
        |u_fire~🔥~نار~حماس fire
        |u_sparkles~✨~لمعان~نجوم sparkles
        |u_thumb~👍~إعجاب~موافقة like
        |u_thumb_down~👎~رفض~لأ dislike
        |u_clap~👏~تصفيق~برافو clap
        |u_wave~👋~باي~سلام wave
        |u_ok~👌~أوكي~تمام ok
        |u_victory~✌️~سلام~نصر victory
        |u_pray~🙏~دعاء~يارب pray
        |u_muscle~💪~قوة~عضلات muscle
        |u_handshake~🤝~اتفاق~مصافحة deal
        |u_eyes~👀~بص~عيون look
        |u_ear~👂~ودن~سمع ear
        |u_brain~🧠~مخ~ذكاء brain
        |u_heart_hands~🫶~قلب بالإيد~حب heart hands
        |u_dog~🐶~كلب~كلاب dog
        |u_cat~🐱~قطة~قطط cat
        |u_horse~🐴~حصان~خيول horse
        |u_lion~🦁~أسد~حيوان lion
        |u_panda~🐼~باندا~حيوان panda
        |u_rabbit~🐰~أرنب~حيوان rabbit
        |u_fox~🦊~ثعلب~حيوان fox
        |u_unicorn~🦄~يونيكورن~خيالي unicorn
        |u_butterfly~🦋~فراشة~طبيعة butterfly
        |u_bee~🐝~نحلة~حشرة bee
        |u_turtle~🐢~سلحفاة~حيوان turtle
        |u_dolphin~🐬~دولفين~بحر dolphin
        |u_apple~🍎~تفاحة~فاكهة apple
        |u_pizza~🍕~بيتزا~أكل pizza
        |u_burger~🍔~برجر~أكل burger
        |u_coffee~☕~قهوة~مشروب coffee
        |u_tea~🍵~شاي~مشروب tea
        |u_cake~🎂~تورتة~حلويات cake
        |u_chocolate~🍫~شوكولاتة~حلويات chocolate
        |u_sun~☀️~شمس~طقس sun
        |u_moon~🌙~قمر~ليل moon
        |u_rain~🌧️~مطر~طقس rain
        |u_rainbow~🌈~قوس قزح~ألوان rainbow
        |u_snow~❄️~ثلج~شتاء snow
        |u_flower~🌸~زهرة~ورد flower
        |u_rose~🌹~وردة~حب rose
        |u_tree~🌳~شجرة~طبيعة tree
        |u_car~🚗~عربية~سيارة car
        |u_plane~✈️~طائرة~سفر plane
        |u_train~🚆~قطار~سفر train
        |u_bike~🚲~عجلة~دراجة bike
        |u_house~🏠~بيت~منزل home
        |u_school~🏫~مدرسة~تعليم school
        |u_book~📚~كتب~قراءة book
        |u_laptop~💻~كمبيوتر~تقنية laptop
        |u_phone~📱~موبايل~هاتف phone
        |u_camera~📷~كاميرا~تصوير camera
        |u_music~🎵~موسيقى~أغاني music
        |u_game~🎮~جيمز~ألعاب game
        |u_ball~⚽~كرة~رياضة football
        |u_basket~🏀~سلة~رياضة basketball
        |u_medal~🏅~ميدالية~فوز medal
        |u_trophy~🏆~كأس~بطولة trophy
        |u_gift~🎁~هدية~مناسبة gift
        |u_party2~🎉~احتفال~فرحة party
        |u_clock~🕒~الساعة~وقت clock
        |u_check~✅~صح~موافق check
        |u_no~❌~غلط~رفض wrong
        |u_question~❓~سؤال~استفهام question
        |u_warning~⚠️~تحذير~تنبيه warning
        |u_star2~⭐~نجمة~تقييم star
        |u_100~💯~مية~ممتاز 100
    """).map { it.copy(isSticker = false) }

    val allSelectable: List<NyxSticker> = all + emojis
    private val byId: Map<String, NyxSticker> = allSelectable.associateBy { it.id }

    fun encode(sticker: NyxSticker) = "NYX_STICKER:" + sticker.id
    fun payload(sticker: NyxSticker) = if (sticker.isSticker) encode(sticker) else sticker.emoji
    fun decode(body: String): NyxSticker? =
        if (!body.startsWith("NYX_STICKER:")) null
        else all.firstOrNull { it.id == body.substringAfter(':').take(40) }

    fun visible(
        category: String,
        query: String,
        favoriteIds: Set<String> = emptySet(),
        recentIds: List<String> = emptyList(),
    ): List<NyxSticker> {
        val source = when (category) {
            "الكل" -> allSelectable
            "إيموجي" -> emojis
            "المفضلة" -> favoriteIds.mapNotNull(byId::get)
            "الأخيرة" -> recentIds.mapNotNull(byId::get)
            else -> packs.firstOrNull { it.first == category }?.second.orEmpty()
        }
        val term = query.trim().lowercase()
        return if (term.isEmpty()) source else source.filter { sticker ->
            listOf(sticker.id, sticker.emoji, sticker.label, sticker.pack, sticker.keywords)
                .any { it.lowercase().contains(term) }
        }
    }
}


private object OpenMojiAssetCache {
    private const val VERSION = "17.0.0"
    private const val MAX_IMAGE_BYTES = 512 * 1024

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
                if (connection.contentLengthLong > MAX_IMAGE_BYTES) return null
                val bytes = connection.inputStream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_IMAGE_BYTES) return null
                        output.write(buffer, 0, count)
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

@Composable
fun StickerPickerDialog(
    prefs: Prefs,
    onDismiss: () -> Unit,
    onSelected: (NyxSticker) -> Unit,
) {
    var selectedCategory by rememberSaveable { mutableStateOf("الكل") }
    var search by rememberSaveable { mutableStateOf("") }
    val favorites = remember(prefs.accountUsername, prefs.username) {
        mutableStateListOf<String>().apply { addAll(prefs.stickerFavorites()) }
    }
    val recent = remember(prefs.accountUsername, prefs.username) {
        mutableStateListOf<String>().apply { addAll(prefs.recentStickers()) }
    }
    val categories = listOf("الكل", "إيموجي", "المفضلة", "الأخيرة") + StickerCatalog.packs.map { it.first }
    val visible = StickerCatalog.visible(selectedCategory, search, favorites.toSet(), recent.toList())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("استيكرات وإيموجي Nyx") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("ابحث بالاسم أو الوصف") },
                    placeholder = { Text("مثلاً: قطة، حب، ضحك، سفر") },
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    categories.forEach { name ->
                        TextButton(onClick = { selectedCategory = name }) {
                            Text(
                                name,
                                color = if (name == selectedCategory) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Text(
                    "${visible.size} عنصر",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyVerticalGrid(columns = GridCells.Fixed(4), modifier = Modifier.height(310.dp)) {
                    items(visible, key = { it.id }) { sticker ->
                        val isFavorite = sticker.id in favorites
                        Surface(
                            color = if (isFavorite) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier.padding(4.dp).clickable {
                                prefs.addRecentSticker(sticker.id)
                                recent.remove(sticker.id)
                                recent.add(0, sticker.id)
                                while (recent.size > 40) recent.removeAt(recent.lastIndex)
                                onSelected(sticker)
                            },
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
                            ) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Spacer(Modifier.weight(1f))
                                    Text(
                                        if (isFavorite) "★" else "☆",
                                        color = if (isFavorite) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.clickable {
                                            val enable = !isFavorite
                                            prefs.setStickerFavorite(sticker.id, enable)
                                            if (enable) favorites.add(sticker.id) else favorites.remove(sticker.id)
                                        }.padding(horizontal = 5.dp),
                                    )
                                }
                                OpenMojiStickerImage(sticker, Modifier.size(42.dp))
                                Text(sticker.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                }
                Text(
                    "رسومات OpenMoji 17.0 · CC BY-SA 4.0 · الصور تُحمّل عند الحاجة وتُخزّن مؤقتًا.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
    )
}
