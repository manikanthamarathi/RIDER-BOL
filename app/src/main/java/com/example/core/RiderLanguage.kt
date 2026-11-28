package com.example.core

import java.util.Locale

data class QuickReplyPhrase(
    val id: String,
    val englishText: String,
    val riderLabel: String,
    val customerMessage: String
)

enum class RiderLanguage(
    val code: String,
    val bcp47: String,
    val englishName: String,
    val nativeName: String,
    val isPriority: Boolean,
    val greeting: String,
    val listeningHint: String,
    val quickReplies: List<QuickReplyPhrase>
) {
    KANNADA(
        code = "kn",
        bcp47 = "kn-IN",
        englishName = "Kannada",
        nativeName = "ಕನ್ನಡ",
        isPriority = true,
        greeting = "ನಮಸ್ಕಾರ! ರೈಡರ್ ಬೋಲ್ ಸಿದ್ಧವಾಗಿದೆ.",
        listeningHint = "ಮಾತನಾಡಿ: ಸ್ವೀಕರಿಸಿ, ಬಿಡಿ, ಗೇಟ್ ಬಳಿ ಇದ್ದೇನೆ...",
        quickReplies = listOf(
            QuickReplyPhrase("at_gate", "At the gate", "ಗೇಟ್ ಹತ್ತಿರ ಇದ್ದೇನೆ", "Hi, I have reached your gate with your order."),
            QuickReplyPhrase("cant_find", "Can't find address", "ವಿಳಾಸ ಸಿಗುತ್ತಿಲ್ಲ", "Hi, I am nearby but unable to locate your exact address. Could you share a landmark?"),
            QuickReplyPhrase("two_mins", "Reaching in 2 mins", "೨ ನಿಮಿಷದಲ್ಲಿ ಬರುತ್ತೇನೆ", "Hi, I am on my way and will reach in 2 minutes."),
            QuickReplyPhrase("come_down", "Please come down", "ದಯವಿಟ್ಟು ಕೆಳಗೆ ಬನ್ನಿ", "Hi, I am waiting downstairs at the entrance with your delivery."),
            QuickReplyPhrase("traffic", "Stuck in traffic", "ಟ್ರಾಫಿಕ್‌ನಲ್ಲಿ ಸಿಲುಕಿದ್ದೇನೆ", "Hi, there is heavy traffic on the route. I will reach as quickly as possible.")
        )
    ),
    TAMIL(
        code = "ta",
        bcp47 = "ta-IN",
        englishName = "Tamil",
        nativeName = "தமிழ்",
        isPriority = true,
        greeting = "வணக்கம்! ரைடர் போல் தயாராக உள்ளது.",
        listeningHint = "பேசுங்கள்: ஏற்றுக்கொள், வேண்டாம், கேட் அருகில்...",
        quickReplies = listOf(
            QuickReplyPhrase("at_gate", "At the gate", "கேட் அருகில் உள்ளேன்", "Hi, I have reached your gate with your order."),
            QuickReplyPhrase("cant_find", "Can't find address", "முகவரி தெரியவில்லை", "Hi, I am nearby but unable to locate your exact address. Could you share a landmark?"),
            QuickReplyPhrase("two_mins", "Reaching in 2 mins", "2 நிமிடத்தில் வருகிறேன்", "Hi, I am on my way and will reach in 2 minutes."),
            QuickReplyPhrase("come_down", "Please come down", "தயவுசெய்து கீழே வாருங்கள்", "Hi, I am waiting downstairs at the entrance with your delivery."),
            QuickReplyPhrase("traffic", "Stuck in traffic", "போக்குவரத்து நெரிசலில் உள்ளேன்", "Hi, there is heavy traffic on the route. I will reach as quickly as possible.")
        )
    ),
    TELUGU(
        code = "te",
        bcp47 = "te-IN",
        englishName = "Telugu",
        nativeName = "తెలుగు",
        isPriority = true,
        greeting = "నమస్కారం! రైడర్ బోల్ సిద్ధంగా ఉంది.",
        listeningHint = "మాట్లాడండి: యాక్సెప్ట్, వద్దు, గేట్ దగ్గర ఉన్నాను...",
        quickReplies = listOf(
            QuickReplyPhrase("at_gate", "At the gate", "గేట్ దగ్గర ఉన్నాను", "Hi, I have reached your gate with your order."),
            QuickReplyPhrase("cant_find", "Can't find address", "అడ్రస్ దొరకడం లేదు", "Hi, I am nearby but unable to locate your exact address. Could you share a landmark?"),
            QuickReplyPhrase("two_mins", "Reaching in 2 mins", "2 నిమిషాల్లో వస్తున్నాను", "Hi, I am on my way and will reach in 2 minutes."),
            QuickReplyPhrase("come_down", "Please come down", "దయచేసి కిందకు రండి", "Hi, I am waiting downstairs at the entrance with your delivery."),
            QuickReplyPhrase("traffic", "Stuck in traffic", "ట్రాఫిక్‌లో ఉన్నాను", "Hi, there is heavy traffic on the route. I will reach as quickly as possible.")
        )
    ),
    MALAYALAM(
        code = "ml",
        bcp47 = "ml-IN",
        englishName = "Malayalam",
        nativeName = "മലയാളം",
        isPriority = true,
        greeting = "നമസ്കാരം! റൈഡർ ബോൾ തയ്യാറാണ്.",
        listeningHint = "സംസാരിക്കുക: സ്വീകരിക്കുക, വേണ്ട, ഗേറ്റിൽ എത്തി...",
        quickReplies = listOf(
            QuickReplyPhrase("at_gate", "At the gate", "ഗേറ്റിൽ എത്തിയിട്ടുണ്ട്", "Hi, I have reached your gate with your order."),
            QuickReplyPhrase("cant_find", "Can't find address", "വിലാസം കണ്ടെത്താനായില്ല", "Hi, I am nearby but unable to locate your exact address. Could you share a landmark?"),
            QuickReplyPhrase("two_mins", "Reaching in 2 mins", "2 മിനിറ്റിൽ എത്തും", "Hi, I am on my way and will reach in 2 minutes."),
            QuickReplyPhrase("come_down", "Please come down", "ദയവായി താഴേക്ക് വരൂ", "Hi, I am waiting downstairs at the entrance with your delivery."),
            QuickReplyPhrase("traffic", "Stuck in traffic", "ട്രാഫിക്കിൽ കുടുങ്ങി", "Hi, there is heavy traffic on the route. I will reach as quickly as possible.")
        )
    ),
    HINDI(
        code = "hi",
        bcp47 = "hi-IN",
        englishName = "Hindi",
        nativeName = "हिन्दी",
        isPriority = true,
        greeting = "नमस्ते! राइडर बोल तैयार है।",
        listeningHint = "बोलिए: एक्सेप्ट करो, छोड़ दो, गेट पर हूँ...",
        quickReplies = listOf(
            QuickReplyPhrase("at_gate", "At the gate", "गेट पर आ गया हूँ", "Hi, I have reached your gate with your order."),
            QuickReplyPhrase("cant_find", "Can't find address", "पता नहीं मिल रहा", "Hi, I am nearby but unable to locate your exact address. Could you share a landmark?"),
            QuickReplyPhrase("two_mins", "Reaching in 2 mins", "2 मिनट में पहुँच रहा हूँ", "Hi, I am on my way and will reach in 2 minutes."),
            QuickReplyPhrase("come_down", "Please come down", "कृपया नीचे आइए", "Hi, I am waiting downstairs at the entrance with your delivery."),
            QuickReplyPhrase("traffic", "Stuck in traffic", "ट्रैफिक में फँसा हूँ", "Hi, there is heavy traffic on the route. I will reach as quickly as possible.")
        )
    ),
    ENGLISH(
        code = "en",
        bcp47 = "en-IN",
        englishName = "English (India)",
        nativeName = "English",
        isPriority = false,
        greeting = "Rider Bol ready. Keep your eyes on the road.",
        listeningHint = "Say: Accept, Decline, Brief, At the gate, SOS...",
        quickReplies = listOf(
            QuickReplyPhrase("at_gate", "At the gate", "At the gate", "Hi, I have reached your gate with your order."),
            QuickReplyPhrase("cant_find", "Can't find address", "Can't find address", "Hi, I am nearby but unable to locate your exact address. Could you share a landmark?"),
            QuickReplyPhrase("two_mins", "Reaching in 2 mins", "Reaching in 2 mins", "Hi, I am on my way and will reach in 2 minutes."),
            QuickReplyPhrase("come_down", "Please come down", "Please come down", "Hi, I am waiting downstairs at the entrance with your delivery."),
            QuickReplyPhrase("traffic", "Stuck in traffic", "Stuck in traffic", "Hi, there is heavy traffic on the route. I will reach as quickly as possible.")
        )
    ),
    MARATHI(
        code = "mr",
        bcp47 = "mr-IN",
        englishName = "Marathi",
        nativeName = "मराठी",
        isPriority = false,
        greeting = "नमस्कार! रायडर बोल तयार आहे.",
        listeningHint = "बोला: स्वीकार करा, नको, गेटवर आलो...",
        quickReplies = listOf(
            QuickReplyPhrase("at_gate", "At the gate", "गेटवर आलो आहे", "Hi, I have reached your gate with your order."),
            QuickReplyPhrase("cant_find", "Can't find address", "पत्ता सापडत नाही", "Hi, I am nearby but unable to locate your exact address. Could you share a landmark?"),
            QuickReplyPhrase("two_mins", "Reaching in 2 mins", "२ मिनिटात पोहोचतोय", "Hi, I am on my way and will reach in 2 minutes."),
            QuickReplyPhrase("come_down", "Please come down", "कृपया खाली या", "Hi, I am waiting downstairs at the entrance with your delivery."),
            QuickReplyPhrase("traffic", "Stuck in traffic", "ट्रॅफिकमध्ये अडकलो आहे", "Hi, there is heavy traffic on the route. I will reach as quickly as possible.")
        )
    ),
    BENGALI(
        code = "bn",
        bcp47 = "bn-IN",
        englishName = "Bengali",
        nativeName = "বাংলা",
        isPriority = false,
        greeting = "নমস্কার! রাইডার বোল প্রস্তুত।",
        listeningHint = "বলুন: অ্যাকসেপ্ট, বাদ দিন, গেটে আছি...",
        quickReplies = listOf(
            QuickReplyPhrase("at_gate", "At the gate", "গেটে পৌঁছেছি", "Hi, I have reached your gate with your order."),
            QuickReplyPhrase("cant_find", "Can't find address", "ঠিকানা খুঁজে পাচ্ছি না", "Hi, I am nearby but unable to locate your exact address. Could you share a landmark?"),
            QuickReplyPhrase("two_mins", "Reaching in 2 mins", "২ মিনিটে আসছি", "Hi, I am on my way and will reach in 2 minutes."),
            QuickReplyPhrase("come_down", "Please come down", "দয়া করে নিচে আসুন", "Hi, I am waiting downstairs at the entrance with your delivery."),
            QuickReplyPhrase("traffic", "Stuck in traffic", "ট্র্যাফিকে আটকে আছি", "Hi, there is heavy traffic on the route. I will reach as quickly as possible.")
        )
    ),
    GUJARATI(
        code = "gu",
        bcp47 = "gu-IN",
        englishName = "Gujarati",
        nativeName = "ગુજરાતી",
        isPriority = false,
        greeting = "નમસ્તે! રાઇડર બોલ તૈયાર છે.",
        listeningHint = "બોલો: એક્સેપ્ટ, છોડો, ગેટ પર છું...",
        quickReplies = listOf(
            QuickReplyPhrase("at_gate", "At the gate", "ગેટ પર પહોંચ્યો છું", "Hi, I have reached your gate with your order."),
            QuickReplyPhrase("cant_find", "Can't find address", "સરનામું મળતું નથી", "Hi, I am nearby but unable to locate your exact address. Could you share a landmark?"),
            QuickReplyPhrase("two_mins", "Reaching in 2 mins", "૨ મિનિટમાં આવું છું", "Hi, I am on my way and will reach in 2 minutes."),
            QuickReplyPhrase("come_down", "Please come down", "કૃપા કરીને નીચે આવો", "Hi, I am waiting downstairs at the entrance with your delivery."),
            QuickReplyPhrase("traffic", "Stuck in traffic", "ટ્રાફિકમાં ફસાયો છું", "Hi, there is heavy traffic on the route. I will reach as quickly as possible.")
        )
    ),
    PUNJABI(
        code = "pa",
        bcp47 = "pa-IN",
        englishName = "Punjabi",
        nativeName = "ਪੰਜਾਬੀ",
        isPriority = false,
        greeting = "ਸਤ ਸ੍ਰੀ ਅਕਾਲ! ਰਾਈਡਰ ਬੋਲ ਤਿਆਰ ਹੈ।",
        listeningHint = "ਬੋਲੋ: ਐਕਸੈਪਟ, ਛੱਡੋ, ਗੇਟ ਤੇ ਹਾਂ...",
        quickReplies = listOf(
            QuickReplyPhrase("at_gate", "At the gate", "ਗੇਟ ਤੇ ਪਹੁੰਚ ਗਿਆ ਹਾਂ", "Hi, I have reached your gate with your order."),
            QuickReplyPhrase("cant_find", "Can't find address", "ਪਤਾ ਨਹੀਂ ਮਿਲ ਰਿਹਾ", "Hi, I am nearby but unable to locate your exact address. Could you share a landmark?"),
            QuickReplyPhrase("two_mins", "Reaching in 2 mins", "2 ਮਿੰਟ ਵਿੱਚ ਆ ਰਿਹਾ ਹਾਂ", "Hi, I am on my way and will reach in 2 minutes."),
            QuickReplyPhrase("come_down", "Please come down", "ਕਿਰਪਾ ਕਰਕੇ ਹੇਠਾਂ ਆਓ", "Hi, I am waiting downstairs at the entrance with your delivery."),
            QuickReplyPhrase("traffic", "Stuck in traffic", "ਟ੍ਰੈਫਿਕ ਵਿੱਚ ਫਸਿਆ ਹਾਂ", "Hi, there is heavy traffic on the route. I will reach as quickly as possible.")
        )
    ),
    ODIA(
        code = "or",
        bcp47 = "or-IN",
        englishName = "Odia",
        nativeName = "ଓଡ଼ିଆ",
        isPriority = false,
        greeting = "ନମସ୍କାର! ରାଇଡର୍ ବୋଲ୍ ପ୍ରସ୍ତୁତ।",
        listeningHint = "କୁହନ୍ତୁ: ଗ୍ରହଣ, ଛାଡ଼, ଗେଟ୍ ପାଖରେ...",
        quickReplies = listOf(
            QuickReplyPhrase("at_gate", "At the gate", "ଗେଟ୍ ପାଖରେ ଅଛି", "Hi, I have reached your gate with your order."),
            QuickReplyPhrase("cant_find", "Can't find address", "ଠିକଣା ମିଳୁନାହିଁ", "Hi, I am nearby but unable to locate your exact address. Could you share a landmark?"),
            QuickReplyPhrase("two_mins", "Reaching in 2 mins", "୨ ମିନିଟରେ ପହଞ୍ଚୁଛି", "Hi, I am on my way and will reach in 2 minutes."),
            QuickReplyPhrase("come_down", "Please come down", "ଦୟାକରି ତଳକୁ ଆସନ୍ତୁ", "Hi, I am waiting downstairs at the entrance with your delivery."),
            QuickReplyPhrase("traffic", "Stuck in traffic", "ଟ୍ରାଫିକରେ ଅଟକିଛି", "Hi, there is heavy traffic on the route. I will reach as quickly as possible.")
        )
    ),
    ASSAMESE(
        code = "as",
        bcp47 = "as-IN",
        englishName = "Assamese",
        nativeName = "অসমীয়া",
        isPriority = false,
        greeting = "নমস্কাৰ! ৰাইডাৰ বোল সাজু আছে।",
        listeningHint = "কওক: গ্ৰহণ কৰক, এৰি দিয়ক, গেটত আছোঁ...",
        quickReplies = listOf(
            QuickReplyPhrase("at_gate", "At the gate", "গেটত উপস্থিত হৈছোঁ", "Hi, I have reached your gate with your order."),
            QuickReplyPhrase("cant_find", "Can't find address", "ঠিকনা বিচাৰি পোৱা নাই", "Hi, I am nearby but unable to locate your exact address. Could you share a landmark?"),
            QuickReplyPhrase("two_mins", "Reaching in 2 mins", "২ মিনিটত পাম", "Hi, I am on my way and will reach in 2 minutes."),
            QuickReplyPhrase("come_down", "Please come down", "অনুগ্ৰহ কৰি তললৈ আহক", "Hi, I am waiting downstairs at the entrance with your delivery."),
            QuickReplyPhrase("traffic", "Stuck in traffic", "ট্ৰেফিকত আৱদ্ধ হৈ আছোঁ", "Hi, there is heavy traffic on the route. I will reach as quickly as possible.")
        )
    );

    fun toLocale(): Locale = Locale.forLanguageTag(bcp47)

    companion object {
        fun fromCode(code: String): RiderLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: KANNADA
    }
}
