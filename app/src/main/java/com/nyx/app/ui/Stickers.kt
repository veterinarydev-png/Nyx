package com.nyx.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nyx.app.data.Prefs

data class NyxSticker(
    val id: String,
    val emoji: String,
    val label: String,
    val pack: String,
    val keywords: String = "",
    val isSticker: Boolean = true,
)

object StickerCatalog {
    private fun pack(name: String, raw: String): List<NyxSticker> =
        raw.trim().split("|").mapNotNull { entry ->
            val fields = entry.trim().split("~", limit = 4)
            if (fields.size < 3) null else NyxSticker(
                id = fields[0], emoji = fields[1], label = fields[2], pack = name,
                keywords = fields.getOrElse(3) { "" },
            )
        }

    // Keep original IDs stable so existing sticker messages continue to render.
    val packs: List<Pair<String, List<NyxSticker>>> = listOf(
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

    val all: List<NyxSticker> = packs.flatMap { it.second }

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
                                Text(sticker.emoji, fontSize = 31.sp)
                                Text(sticker.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
    )
}
