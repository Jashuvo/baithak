package com.jubayed.baithak.core

import com.jubayed.baithak.core.Text.capital

/** One sentence of the call, and what it does: promises, asks, decides, answers. */
class Sentence(val utterance: Utterance, val text: String, val place: Int) {
    val who get() = utterance.who
    val voice get() = utterance.voice
    val id get() = utterance.id
    val bangla = Text.isBangla(text)
    val words = Text.words(text)
    val lower = " " + words.joinToString(" ") + " "
    val content = Text.content(text)
    val isQuestion = Acts.isQuestion(this)
    val promise: Acts.Found? = if (isQuestion) null else Acts.promise(this)
    val request: Acts.Found? = Acts.request(this)
    val small = Acts.smallTalk(this)
    /** Broke off before its end: "it's a question of", "and so if we". */
    val cut = Acts.brokenOff(this)
    /** How far it stands by itself, see [Acts.stands]. */
    val stands = Acts.stands(this)
    /** Neither end is missing. */
    val whole = !cut && text.firstOrNull()?.isLowerCase() != true
    override fun toString() = "$who: $text"
}

/** The patterns of speech the notes go by. Each looks at one sentence; [Engine] puts them together across turns. */
object Acts {
    /** [what] is what is to be done, starting at its verb; [owner] is as seen by the speaker: true for themselves, false for the listener, null for both. */
    class Found(val what: String, val self: Boolean?, val third: String? = null, val firm: Boolean = true)

    private fun rx(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    // ---- English

    private const val SOFT = "(?:also |just |then |probably |definitely |quickly |kindly |please |maybe |actually |still |now |first |personally |have to |need to |try to |go ahead and |make sure to |be able to )*"
    private val I_WILL = rx("\\b(?:i'll|i will|i'm going to|i am going to|i'm gonna|i shall|i have to|i've got to|i need to|i must|i should|let me|i can|i could|i'd better) $SOFT([a-z][a-z'-]+)")
    private val WE_WILL = rx("\\b(?:we'll|we will|we're going to|we are going to|we need to|we have to|we must|we should|we've got to|let's|let us) $SOFT([a-z][a-z'-]+)")
    private val THEY_WILL = Regex("\\b([A-Z][a-z]{2,})(?:'ll| will| is going to| has to| needs to| should) $SOFT([a-z][a-z'-]+)")
    private val ASK = rx("\\b(?:(?:can|could|would|will) you(?: guys| all)? $SOFT|please (?:also |just |then |do )?|(?:you need to|you have to|you'll have to|you should|you must|i need you to|i want you to|make sure (?:that )?you|don't forget to|do not forget to|remember to|remind me to|i'd like you to) $SOFT|would you mind )([a-z][a-z'-]+)")
    private val ASK_SIDE = rx("\\b(?:can|could|will|would) (?:someone|somebody|anyone|anybody|one of you|your team|the team)(?: from [a-z ]{3,20}?)? $SOFT(?=[a-z])([a-z][a-z'-]+)")

    /** Verbs that say how someone feels or knows, or keep the talk going. None is a job. */
    private val NO_JOB = setOf(
        "be", "hear", "see", "think", "know", "remember", "understand", "agree", "have", "need", "want", "like", "guess", "say", "hope", "believe", "feel", "mean", "wait",
        "imagine", "assume", "suppose", "tell", "repeat", "hold", "stop", "never", "not", "always", "do", "love", "hate", "wonder", "wish", "miss", "live", "stay", "talk", "speak",
        "go", "get", "start", "begin", "move", "continue", "come", "listen", "excuse", "bear", "sorry", "let", "put", "no", "yes", "because", "since", "so", "and", "if", "then", "when", "i", "the", "it", "that", "a", "we", "you", "is", "are", "was", "were",
        "expect", "rely", "press", "admit", "limit", "able", "take", "turn", "hand", "pass", "jump", "touch", "add", "echo", "stick", "leave", "point", "highlight", "emphasize", "reiterate", "apologize", "obviously", "of", "maintain", "benefit", "grow", "become", "find", "provide", "ask", "give", "answer", "focus", "actually", "basically", "characterize", "address", "comment", "clarify",
    )
    /** [NO_JOB] verbs that are one after all with the right words behind them. */
    private val JOB_AFTER = mapOf(
        "tell" to rx("^tell (?!you (?:the truth|what|that|something)|me\\b)(?:the |my |our |your |him|her|them|you (?:about|when|if|by)|[A-Z])"),
        "get" to rx("^get (?:back|the |you |it (?:done|fixed|ready|to)|someone|approval|access|a |an )"),
        "talk" to rx("^talk (?:to|with) (?!you)"), "speak" to rx("^speak (?:to|with) (?!you)"),
        "see" to rx("^see (?:if|whether|what (?:i|we) can)"), "go" to rx("^go (?:through|over|to) (?:the|your|my) (?:document|doc|file|report|contract|code|office|bank|logs?)"),
        "put" to rx("^put (?:the|it|a|together|your|my)"), "start" to rx("^start (?:the |on |with the |working|writing|preparing|testing|a |using )"),
        "move" to rx("^move (?:the|it|our|your|my|this)"), "have" to rx("^have (?:it|the|a|this|that) .{0,30}(?:ready|done|finished|sent)"),
        "let" to rx("^let (?:you|him|her|them|everyone|the|[A-Z][a-z]+) .{0,20}know"),
        "begin" to rx("^begin (?:the|with the)"), "come" to rx("^come back (?:to you|with)"), "not" to rx("^not (?:promise|forget|share|send|release|deploy|publish|touch|change|tell)"),
        "stop" to rx("^stop (?:the|using|sending)"), "do" to rx("^do (?:the|a|that by|it (?:by|today|tomorrow|tonight|on)|this (?:by|today|tomorrow))"),
        "take" to rx("^take (?:care of|over|the lead|notes|it (?:up|from there|offline)|a look at|them through|down|(?:the|a) (?:backup|screenshot|minutes))"),
        "turn" to rx("^turn (?:on|off|it (?:on|off))"), "hand" to rx("^hand (?:over (?:the|my|our)|in)"), "pass" to rx("^pass (?:it|the|this|them) (?:on|to|along)"), "add" to rx("^add (?!to (?:that|this|what)|.{0,24}\\b(?:comment|point|thought|colou?r|context)\\b|that\\b)"),
        "touch" to rx("^touch base"), "leave" to rx("^leave (?:the|a|your)"), "point" to rx("^point (?:the|it|them) .{0,20}to"), "find" to rx("^find (?!(?:a|the|some) way|that\\b|it (?:hard|interesting|difficult))"),
        "provide" to rx("^provide (?!to\\b)(?!.{0,40}\\b(?:sense|idea|colou?r|overview|update|help|context|details?)\\b)"),
        "ask" to rx("^ask (?!you\\b|.{0,24}\\bquestions?\\b)"), "give" to rx("^give (?!.{0,30}\\b(?:sense|idea|colou?r|overview|update|framework|example|background|context|thoughts?|credit|shout|guidance|flavou?r|picture)\\b)"),
        "answer" to rx("^answer (?!.{0,24}\\bquestions?\\b|that\\b|it\\b)"), "focus" to rx("^focus on (?:the|your|my)"), "address" to rx("^address (?!that\\b|it\\b|.{0,24}\\bquestions?\\b)"), "comment" to rx("^comment on the (?:doc|document|ticket|pr|design)"), "clarify" to rx("^clarify (?:with|the)"),
        "wait" to rx("^wait for (?:the|your|his|her|their|approval)"),
    )

    private val TURN = rx("[,;]? (?:and|but|so|then) (?:i|we|you|they|he|she|it|that|this|there|what|if|when)\\b")
    private val BECAUSE = rx("[,;]? (?:because|since|cause|as long as|otherwise|which means)\\b")

    /** From its verb to where the job ends: the reason after "because" and a new "and you…" are left out. */
    private fun job(text: String, verbAt: Int): String {
        var s = text.substring(verbAt).trim()
        BECAUSE.find(s)?.let { if (it.range.first > 8) s = s.substring(0, it.range.first) }
        TURN.find(s)?.let { if (it.range.first > 12) s = s.substring(0, it.range.first) }
        return s.trim(' ', ',', '.', '?', '!', ';', '।')
    }

    private fun isJob(what: String): Boolean {
        val verb = what.substringBefore(' ').lowercase().trim(',')
        if (what.length < 4 || !what.contains(' ')) return verb !in NO_JOB && verb.length > 3 && verb !in setOf("sure", "okay")
        if (verb in NO_JOB) return JOB_AFTER[verb]?.containsMatchIn(what) == true
        return !rx("^(look forward|catch up|call it|thank|repeat|check (?:if|whether) (?:you|i) can hear|hear|share my screen|mute|unmute|pick up|hang up|say)").containsMatchIn(what)
    }

    /** Asked for on the spot and answered on the spot: a question, however it is put. With a day it is a job again. */
    private val TELL_ME = rx("^(?:help (?:me|us) (?:understand|see|follow)|explain|describe|clarify|elaborate|tell (?:me|us)|(?:give|share with|show) (?:me|us) (?:a |an |some |one |the )?(?:quick |short |brief |rough |simple |more |bit )*(?:example|idea|sense|overview|picture|background|details?|introduction|intro|summary)|remind (?:me|us) (?:what|who|when|where|how|why|again)|walk (?:me|us) through|(?:show|teach) (?:me|us) how|update (?:me|us) (?:how|on|about|where|what)|(?:talk|speak) (?:a (?:little |bit )+)?(?:about|to (?:that|this|the|how|what))|comment on|expand on|touch on|remind us|discuss|help us)\\b")
    private val A_DAY = rx("\\b(?:by|before|today|tomorrow|tonight|next week|monday|tuesday|wednesday|thursday|friday|saturday|sunday|email|e-mail|in writing|document)\\b")

    /** What a "we will" has to do to be a job for somebody; most of them only tell how things are going to be. */
    private val WE_JOB = ("send share fix check test deploy release launch move schedule call meet review update prepare write book arrange set create build finish complete finalize finalise migrate upload install buy order pay invite ask contact email mail sign submit publish post organize organise " +
        "plan confirm verify discuss follow run investigate look collect get start do let make put talk speak give take have order sync revisit go hire replace remove switch change upgrade renew roll restart document draft present demo print deliver ship pick bring").split(' ').toSet()

    private fun plain(s: String) = s.replace('’', '\'')

    private fun english(s: Sentence, rx: Regex, group: Int = 1): String? {
        val t = plain(s.text)
        for (m in rx.findAll(t)) { val what = job(t, m.groups[group]!!.range.first); if (isJob(what)) return what }
        return null
    }

    // ---- Bangla

    private fun bn(s: String) = Text.nfc(s)
    private val BN_VERBS = "কর|দি|দে|নি|নে|আস|দেখ|জানা|পাঠা|বল|রাখ|আন|লিখ|লেখ|বানা|কিন|বস|শুন|ধর|চালা|বদলা|ঠিক কর|তুল|খুঁজ|পড়|পৌঁছা|বুঝা|শেখা|মিলা|সাজা|নামা|উঠা|লাগা|ছাড়|কাট|গুছা|যোগ কর|ফেল|খুল|সার|মুছ|চেক কর|গোছা"
    private val BN_PROMISE = Regex(bn("(?:^| )(?:$BN_VERBS)(?:বো|ব)(?= |$)"))
    private val BN_ASK = Regex(bn("(?:^| )(?:$BN_VERBS)(?:বেন|বা|বে|ুন|িয়েন|িয়েন|েন তো|ান তো)(?= |$)"))
    private val BN_CAN_YOU = Regex(bn("(?:তে|ে) (?:পারবেন|পারেন|পারবা|পারবে|পারো)(?: কি)?(?= |$)"))
    private val BN_MUST = Regex(bn("তে (?:হবে|হইবে)(?= |$)|(?: )লাগবে(?= |$)"))
    private val BN_PLEASE = Regex(bn("(?:^| )(?:প্লিজ|দয়া করে|দয়া করে|অনুগ্রহ করে)(?= |$)"))
    private val BN_THIRD = Regex(bn("(?:^| )(?:উনি|তিনি|ওনারা|উনারা|তারা|ওরা|সে)(?= |$)"))
    private val BN_NOT = Regex(bn(" না(?= |$)"))
    private val BN_OPENING = Regex(bn("^(?:(?:হ্যাঁ|জি|জ্বি|আচ্ছা|ঠিক আছে|ওকে|অবশ্যই|তাহলে|তো|ভাই|না ভাই|হুম)[,।\\s]+)+"))

    fun promise(s: Sentence): Found? {
        if (s.bangla) {
            val neg = BN_NOT.containsMatchIn(s.lower)
            if (BN_PROMISE.containsMatchIn(s.lower) && !neg && !BN_THIRD.containsMatchIn(s.lower)) return Found(s.text.replace(BN_OPENING, "").trim(), if (s.lower.contains(bn(" আমরা "))) null else true)
            if (BN_MUST.containsMatchIn(s.lower) && !neg && s.words.size > 2) {
                val self = when { s.lower.contains(bn(" আমাকে ")) || s.lower.contains(bn(" আমার ")) -> true; s.lower.contains(bn(" আপনাকে ")) || s.lower.contains(bn(" তোমাকে ")) -> false; else -> null }
                return Found(s.text.replace(BN_OPENING, "").trim(), self, firm = false)
            }
            return null
        }
        // Not a promise if it only might be one.
        if (rx("\\b(i don't think|i'm not sure|if you want me|i wish|should i|shall i|i would have|i could have)\\b").containsMatchIn(plain(s.text))) return null
        english(s, I_WILL)?.let { what ->
            val t = plain(s.text); val lead = t.substring(0, t.indexOf(what).coerceAtLeast(0)).lowercase()
            if (what.startsWith("not ")) return null
            return Found(what, true, firm = !lead.trimEnd().endsWith("i can") && !lead.contains("i could") && !lead.contains("i should"))
        }
        for (m in THEY_WILL.findAll(plain(s.text))) {
            val name = m.groupValues[1]
            if (name.lowercase() in Text.STOP || name in NOT_NAMES) continue
            val what = job(plain(s.text), m.groups[2]!!.range.first)
            if (isJob(what)) return Found(what, null, third = name)
        }
        english(s, WE_WILL)?.takeIf { w -> w.substringBefore(' ').lowercase() in WE_JOB || A_DAY.containsMatchIn(w) }?.let { return Found(it, null, firm = !plain(s.text).lowercase().contains("should")) }
        return null
    }

    fun request(s: Sentence): Found? {
        if (s.bangla) {
            if (BN_THIRD.containsMatchIn(s.lower)) return null
            val asks = BN_CAN_YOU.containsMatchIn(s.lower) || BN_ASK.containsMatchIn(s.lower) || BN_PLEASE.containsMatchIn(s.lower)
            if (!asks || s.words.size < 3 || s.lower.contains(bn(" কেমন ")) || s.lower.contains(bn(" আমি "))) return null
            // "When will you do it?" asks for a day, not for the deed.
            if (Regex(bn(" (?:কবে|কখন|কেন|কোথায়|কত|কীভাবে|কিভাবে) ")).containsMatchIn(s.lower)) return null
            return Found(s.text.replace(BN_OPENING, "").trim(), false)
        }
        val t = plain(s.text)
        if (rx("\\b(can|could) you (hear|see|repeat|say|speak|believe|imagine|tell me (?:why|how|what))").containsMatchIn(t)) return null
        return (english(s, ASK) ?: english(s, ASK_SIDE))?.takeUnless { TELL_ME.containsMatchIn(it) && !A_DAY.containsMatchIn(t) }?.let { Found(it, false) }
    }

    // ---- What a reply says

    private val YES = rx("^(?:(?:hmm|oh|ah|well|and|so|great|perfect|thanks),? )?(yes|yeah|yep|yup|sure|okay|ok|of course|definitely|will do|no problem|fine|absolutely|alright|all right|got it|certainly|done|perfect|sounds good|that works|works for me|i agree|agreed|i will|i'll|great)\\b|\\bworks(?: for (?:me|us))?[.!]?$|\\bmakes sense\\b")
    private val NO = rx("^(?:(?:hmm|oh|well|actually),? )?(no|nope|sorry|not really|unfortunately)\\b|\\b(?:can't|cannot|won't be able|does not work|doesn't work|not possible)\\b")
    private val NO_BUT_FINE = rx("^no (?:problem|worries|issue)")
    private val UNSURE = rx("\\b(not sure|don't know|do not know|no idea|not yet|have to check|need to check|let me check|will check|i'll check|will ask|i'll ask|will find out|i'll find out|let you know|get back to you|hard to say|depends|not certain|can't say|no answer)\\b")
    private val BN_YES = Regex(bn("^ (?:হ্যাঁ|জি|জ্বি|আচ্ছা|ঠিক আছে|ওকে|অবশ্যই|হুম|নিশ্চয়ই|পারবো|পারব|খুব ভালো) "))
    private val BN_NO = Regex(bn("^ (?:না|নাহ|সরি|দুঃখিত) |(?: )(?:পারবো না|পারব না|সম্ভব না|হবে না|সম্ভব নয়) "))
    private val BN_UNSURE = Regex(bn("(?: )(?:জানি না|জানিনা|বলতে পারছি না|দেখতে হবে|নিশ্চিত না|এখনো না|এখনও না|খোঁজ নিয়ে|জিজ্ঞেস করে) "))

    fun yes(s: Sentence) = if (s.bangla) BN_YES.containsMatchIn(s.lower) && !BN_NO.containsMatchIn(s.lower) else YES.containsMatchIn(plain(s.text)) && !(NO.containsMatchIn(plain(s.text)) && !NO_BUT_FINE.containsMatchIn(s.text))
    fun no(s: Sentence) = if (s.bangla) BN_NO.containsMatchIn(s.lower) else NO.containsMatchIn(plain(s.text)) && !NO_BUT_FINE.containsMatchIn(s.text)
    fun unsure(s: Sentence) = if (s.bangla) BN_UNSURE.containsMatchIn(s.lower) else UNSURE.containsMatchIn(plain(s.text))

    // ---- Questions, decisions, risks

    private val ASKS = rx("^(?:(?:so|and|but|okay|ok|well|hmm|also|now|then|actually|by the way),? )*(who|what|when|where|why|how|which|whose|is|are|was|were|do|does|did|can|could|will|would|should|shall|have|has|any)\\b(?! (?:you can see|i think|happened is))")
    /** "When business is bad, it…": begins like a question and tells something. */
    private val LED = rx("^(?:(?:so|and|but|okay|ok|well|also|now|then),? )*(?:when|where|which|who|whose|how|what|why)\\b(?!(?: \\S+)? (?:is|are|do|does|did|can|could|will|would|should|was|were|has|have|about|many|much|long|if)\\b)")
    private val ASKS_LONG = rx("^(?:(?:so|and|but|okay|ok|well|also|now|then|maybe|just),? )*(?:(?:what|how|why|when|where) (?:do|does|did|is|are|was|were|can|could|will|would|should|much|many|long|about)|(?:can|could|do|did|would|will|are|have) you|is there|are there)\\b")
    private val BN_ASKS = Regex(bn("(?: )(?:কি|কী|কবে|কখন|কেন|কোথায়|কত|কতো|কীভাবে|কিভাবে|কে|কোন|কোনটা|কেমন|নাকি) "))
    fun isQuestion(s: Sentence): Boolean = s.text.trimEnd().endsWith("?") ||
        if (s.bangla) BN_ASKS.containsMatchIn(s.lower) && !s.text.contains(bn("কি না")) else (s.words.size in 3..18 && ASKS.containsMatchIn(plain(s.text)) && !(s.text.trimEnd().endsWith(".") && LED.containsMatchIn(plain(s.text))) || s.words.size > 18 && ASKS_LONG.containsMatchIn(plain(s.text))) && !plain(s.text).lowercase().startsWith("what we")

    private val DECIDES = rx("\\b(?:let's (?:go with|do|use|keep|stick|take|not|make it|have it|move it|say|launch|release|start|skip|drop|postpone|push)|we(?:'ve| have)? (?:agreed|decided|agree)|so we agreed?|we(?:'re| are) (?:going with|not going to|settling)|(?:we'll|we will|we should) (?:go with|stick with|use|keep|not)|(?:it's|that's|this is) (?:final|decided|settled|confirmed)|final decision|decision is|the plan is|agreed (?:on|to|that)|we(?:'ve| have) chosen|(?:is|was|been|got) approved|go ahead with)\\b")
    private val BN_DECIDES = Regex(bn("সিদ্ধান্ত|ফাইনাল|চূড়ান্ত|চূড়ান্ত|(?:নেওয়া|নেওয়া|করা|রাখা|দেওয়া|দেওয়া) হোক|ঠিক হলো|তাহলে আমরা"))
    fun decides(s: Sentence): Boolean = !(s.text.trimEnd().endsWith("?")) && s.words.size >= 4 && (if (s.bangla) BN_DECIDES.containsMatchIn(Text.nfc(s.text)) else DECIDES.containsMatchIn(plain(s.text)))

    private val PROPOSES = rx("\\b(i think we (?:can|should|could)|we (?:should|could|can)|how about|what if we|my suggestion|i suggest|i'd suggest|why don't we|maybe we (?:should|can)|i would (?:go|suggest|say))\\b")
    fun proposes(s: Sentence) = !s.bangla && s.words.size >= 6 && PROPOSES.containsMatchIn(plain(s.text))

    private val RISK = rx("\\b(risks?|risky|worried|worry|concern(?:ed)?|block(?:ed|er|ing)|stuck|delay(?:ed)?|fail(?:s|ed|ing|ure)?|problems?|issues?|broken|down for|complain(?:ts?|ed)|pending|behind schedule|too (?:long|slow|late|expensive)|not enough|expire[sd]?|overdue|missing|crash(?:es|ed)?|bugs?)\\b")
    private val BN_RISK = Regex(bn("সমস্যা|ঝুঁকি|দেরি|আটকে|বাকি আছে|বন্ধ|নষ্ট|অভিযোগ|ব্যর্থ|বেশি খরচ|চিন্তা"))
    fun risk(s: Sentence): Int = if (s.isQuestion || s.words.size < 5) 0 else if (s.bangla) BN_RISK.findAll(Text.nfc(s.text)).count() else RISK.findAll(s.text).map { it.value.lowercase() }.distinct().count() +
        (if (rx("\\b(risk|worried|concern|blocked|blocker)").containsMatchIn(s.text)) 2 else 0) - (if (rx("\\bno (?:problem|issue|risk)s?\\b").containsMatchIn(s.text)) 3 else 0) - (if (rx("\\b(last time|yesterday|was a|were)\\b").containsMatchIn(s.text)) 1 else 0)

    private val SMALL = rx("^(?:hi|hello|hey|good (?:morning|afternoon|evening)|bye|goodbye|thank(?:s| you)|see you|talk to you|can you hear me|how are you|i can hear|you're welcome|no,? that's all|that's all|anything else|nice to|have a (?:good|nice|great)|take care|one (?:second|moment|sec)|hold on|just a (?:second|moment|minute))\\b|\\b(?:can you hear me|i can hear you|hear me okay|everything from my side|you're on mute|(?:i|i'm|i am|i was) (?:just )?(?:joined|joining|running|a bit|a little)? ?late)\\b|^(?:so |and |yeah |yes )?(?:this is|my name is|i'm|i am) [a-z]+(?: [a-z]+)? (?:here|from|with|speaking)\\b")
    /** What keeps a meeting going and says nothing itself. */
    private val KIND = rx("\\bhope (?:you|you're|your|everyone|everybody|all|the team|this)\\b.{0,40}\\b(?:well|safe|good|healthy|fine|doing|weekend|holidays?)\\b|\\b(?:good|great|nice|excellent) job\\b|\\bcongrat\\w*\\b|\\bhow(?:'s| is| are) (?:it|everything|things|everyone|everybody|you)\\b.{0,12}(?:going|doing|today)\\b|\\bplease (?:limit|mute|unmute)\\b")
    private val HOUSE = rx("\\b(?:next|first|last|final|second|third|another|one more|follow-?up|my|our|your|quick) questions?\\b|\\bpress (?:star|hash|pound)|\\bopen (?:the|up the) (?:lines?|floor)\\b|\\bthank(?:s| you)(?: very much| so much)? for (?:taking|joining|your|the|that)\\b|\\b(?:turn|hand|pass) (?:it|the call|things) (?:back |over )*to\\b|\\bgood luck\\b|\\bplease go ahead\\b|\\bquestion from\\b|\\byour line is\\b|^(?:so |and |okay )?(?:the |my )?(?:first|second|third|last|other|next) (?:one|thing|point|part),? (?:is|was) (?:on|about|just)\\b(?=.{0,60}$)|^thanks?(?: you)? (?:guys|everyone|everybody|all|so much)\\b")
    private val BN_SMALL = Regex(bn("হ্যালো|আসসালামু|সালাম|কেমন আছেন|ভালো আছি|ভালো আছে|আল্লাহ হাফেজ|খোদা হাফেজ|ধন্যবাদ|আলহামদুলিল্লাহ|শুনতে পা|আর কিছু"))
    fun smallTalk(s: Sentence): Boolean = if (s.bangla) BN_SMALL.containsMatchIn(Text.nfc(s.text)) && s.words.size < 9 else (SMALL.containsMatchIn(plain(s.text)) && s.words.size < 12) || (KIND.containsMatchIn(plain(s.text)) && s.words.size < 16) || (HOUSE.containsMatchIn(plain(s.text)) && s.words.size < 26 && !s.text.trimEnd().endsWith("?")) || s.content.isEmpty() && s.words.size < 6

    private val BROKEN = rx("(?:\\b(?:the|a|an|and|or|but|because|which|our|their|my|very|than|gives|gives us|whether|and then|kind of|sort of|a lot of|such as|in terms of)|\\b(?:and|so|but|if|when|that|because|as|where|which|what) (?:we|i|you|they|it|he|she|there|if)|(?:\\S+ ){4,}(?:of|to|is|are|from|as|when|if|what|at|with the))[,. ]*$")
    /** How far a sentence stands by itself, 0.35 to 1: "Price of iron to the local energy that's available" names a thing and says nothing of it, and "The it's the banks" was begun twice. */
    fun stands(s: Sentence): Double {
        if (s.bangla) return 1.0
        val t = plain(s.text).trim().replace(LEAD, ""); val main = t.replace(UNDER, " ")
        val says = when { TO.containsMatchIn(t) -> .35; VERB.containsMatchIn(main) -> 1.0; UNDER.find(t)?.range?.first == 0 && VERB.containsMatchIn(t) -> .8; DOES.containsMatchIn(main) -> .8; else -> .35 }
        return says * (if (TWICE.containsMatchIn(t)) .55 else 1.0)
    }
    private val LEAD = rx("^(?:(?:so|and|but|yes|yeah|no|well|okay|ok|now|again|also|exactly|then|because)[, ]+)+")
    private val UNDER = rx("\\b(?:that|which|who|whom|whose|where|when|while|if|because|since|as|after|before|until|than|what|how|whether)\\b[^,;]*")
    private val VERB = rx("\\b(?:i|we|you|they|he|she|it|there|this|these|those|everyone|somebody|nobody)(?:'(?:m|re|s|ve|ll|d))? [a-z]|\\b(?:is|are|am|was|were|has|have|had|will|would|can|could|should|may|might|must|does|do|did|won't|can't|cannot|isn't|aren't|wasn't|weren't|don't|doesn't|didn't|hasn't|haven't|goes|needs|wants|means|says|costs|starts|ends|expires|happens|runs|looks|comes|takes|works)\\b|[a-z]'(?:s|re|ve|ll) [a-z]")
    private val DOES = rx("\\b(?:[a-z]{3,}ed|went|came|sent|told|said|made|broke|began|took|gave|found|met|saw|left|lost|got|paid|bought|sold|built|kept|put)\\b")
    private val TO = rx("^to [a-z]")
    private val TWICE = rx("\\b(?:the|a|an|my|our|your|their) (?:it's|that's|we|i|you|they|he|she|is|are|was|were|so|and|but|because)\\b|\\b(?:it|we|they|i) (?:so|and|but)\\b|\\b(?:is|are|was|were) (?:is|are|was|were|we)\\b|\\b(?:they|we|i|he|she) (?:they|we|i|he|she|it)\\b|\\bthat (?:that|the combination|yes)\\b|\\b(?:this|that|it) would be (?:this|that|it)\\b|\\b(?:with|of|at|for) (?:we're|we are|is|are)\\b|\\bfor (?:im|the for)\\b")

    fun brokenOff(s: Sentence): Boolean = !s.bangla && !s.text.trimEnd().endsWith("?") && BROKEN.containsMatchIn(plain(s.text))

    private val NOT_NAMES = setOf("Everybody", "Everyone", "Nobody", "Somebody", "Someone", "Anybody", "What", "That", "This", "There", "Then", "Which", "Who", "Yes", "Okay", "Sure", "People", "Things", "Nothing", "Something", "Everything", "God", "Hopefully")

    // ---- Seen from the reader's side

    private val PRONOUN = rx("\\b(i'm|i'll|i've|i'd|i am|i was|i|me|myself|my|mine|you're|you'll|you've|you are|yourself|yours|your|you)\\b")
    private val GROUP = rx("\\b(you're|you'll|you've|you are|yourself|yours|your|you)\\b")
    private val OBJECT = rx("^\\s*(?:$|[.,;?!]|and\\b|or\\b|by\\b|on\\b|in\\b|at\\b|to\\b|about\\b|with\\b|when\\b|if\\b|that\\b|the\\b|a\\b|an\\b|tomorrow\\b|today\\b|right\\b|before\\b|after\\b|for\\b|some\\b|this\\b|know\\b|it\\b|all\\b|as\\b|from\\b)")

    /**
     * The sentence as the phone's owner would read it about their own call: "I" becomes "you" when they
     * said it and the speaker's name when someone else did, and "you" the other way round. [to] is the voice it was
     * said to; null for everybody. Bangla verbs carry the person in their endings, so Bangla stays in the speaker's own words.
     */
    fun toReader(text: String, by: Int, to: Int?, info: CallInfo): String {
        if (Text.isBangla(text)) return text
        var t = plain(text)
        // Said by the owner to a whole group: "you" would now point at the owner.
        if (to == null && by == 0) t = GROUP.replace(t) { m -> when (m.value.lowercase()) { "you're", "you are" -> "they are"; "you'll" -> "they will"; "you've" -> "they have"; "yours" -> "theirs"; "yourself" -> "themselves"; "your" -> "their"; else -> if (m.range.first == 0 || Regex("(?:\\b(?:and|but|so|if|when|because|that|what|where|do|did|can|could|will|would|are|have))\\s+$", RegexOption.IGNORE_CASE).containsMatchIn(t.substring(0, m.range.first))) "they" else "them" } }
        return PRONOUN.replace(t) { m ->
            val w = m.value.lowercase(); val aboutSpeaker = w.startsWith("i") || w.startsWith("m")
            if (!aboutSpeaker && to == null) return@replace m.value
            val whom = if (aboutSpeaker) by else to!!
            val reader = whom == 0; val name = if (reader) "" else info.short(whom)
            val rest = t.substring(m.range.last + 1); val before = t.substring(0, m.range.first)
            // "Speaker 3 thinks" reads badly; without a name it is "they", and the verb stays as it was.
            if (!reader && info.many && whom !in info.people) return@replace when (w) {
                "i'm", "i am", "you're", "you are" -> "they are"; "i was" -> "they were"; "i'll", "you'll" -> "they will"; "i've", "you've" -> "they have"; "i'd" -> "they would"
                "my", "your" -> "their"; "mine", "yours" -> "theirs"; "myself", "yourself" -> "themselves"; "me" -> "them"
                "you" -> if (before.isNotBlank() && OBJECT.containsMatchIn(rest)) "them" else "they"; else -> "they"
            }
            val isObject = w == "me" || (w == "you" && before.isNotBlank() && OBJECT.containsMatchIn(rest) && !rx("(?:^|\\b(?:and|but|so|if|when|because|that|what|where|do|did|can|could|will|would|are|have))\\s+$").containsMatchIn(before))
            when (w) {
                "i'm", "i am", "you're", "you are" -> if (reader) "you are" else "$name is"
                "i was" -> if (reader) "you were" else "$name was"
                "i'll", "you'll" -> if (reader) "you will" else "$name will"
                "i've", "you've" -> if (reader) "you have" else "$name has"
                "i'd" -> if (reader) "you would" else "$name would"
                "my", "your" -> if (reader) "your" else "$name's"
                "mine", "yours" -> if (reader) "yours" else "$name's"
                "myself", "yourself" -> if (reader) "yourself" else name
                else -> if (reader) "you" else if (isObject) name else name
            }
        }.let { r -> listOfNotNull(by, to).filter { it != 0 }.distinct().fold(r) { x, v -> fixVerbs(x, info.short(v)) } }.trim().capital()
    }

    /** "Nadia have" and "Nadia need" after a swap: the verb follows the name. */
    private fun fixVerbs(s: String, name: String): String {
        val n = Regex.escape(name)
        var t = Regex("\\b$n (have|do|need|want|think|know|agree|remember|like|see|say|hope|expect|prefer|believe|don't|haven't|are|were)\\b").replace(s) { m ->
            "$name " + when (val v = m.groupValues[1]) { "have" -> "has"; "do" -> "does"; "don't" -> "doesn't"; "haven't" -> "hasn't"; "are" -> "is"; "were" -> "was"; else -> v + "s" }
        }
        t = Regex("\\b(can|could|will|would|did|does|to|let) $n (has|does|needs|wants|thinks|knows|agrees|remembers|likes|sees|says)\\b").replace(t) { m -> "${m.groupValues[1]} $name " + when (val v = m.groupValues[2]) { "has" -> "have"; "does" -> "do"; else -> v.dropLast(1) } }
        return t
    }
}
