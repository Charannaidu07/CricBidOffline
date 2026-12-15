package `in`.cricbid.offline

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

data class TeamMetadata(
    val code: String,
    val fullName: String,
    val primaryColor: Int,
    val accentColor: Int,
    val preAuctionPurseLakhs: Int,
    val currentRemainingPurseLakhs: Int
)

data class TeamStanding(
    val memberId: String,
    val ownerName: String,
    val teamCode: String,
    val isAi: Boolean,
    val squadSize: Int,
    val overseasCount: Int,
    val rtmLeft: Int,
    val purseLeft: Int,
    val totalSpent: Int,
    val squadRatingSum: Int,
    val xiRatingSum: Int,
    val xiAvgRating: Double,
    val squadAvgRating: Double,
    val balanceBonus: Int,
    val depthBonus: Int,
    val powerScore: Int,
    val topPlayerName: String,
    val topPlayerRating: Int,
    val roleCounts: Map<String, Int>,
    val playingXiNames: Set<String>
)

data class AuctionAwards(
    val champion: TeamStanding?,
    val mostExpensive: JSONObject?,
    val mvpBuy: JSONObject?,
    val bestValue: JSONObject?
)

data class UpcomingSetGroup(
    val setCode: String,
    val setTitle: String,
    val isCurrentSet: Boolean,
    val players: List<JSONObject>
)

data class RoleBounds(
    val squadSize: Int,
    val minWk: Int,
    val maxWk: Int,
    val minBat: Int,
    val maxBat: Int,
    val minAr: Int,
    val maxAr: Int,
    val minBowl: Int,
    val maxBowl: Int
) {
    fun minFor(role: String): Int = when (role) {
        "WK" -> minWk
        "BAT" -> minBat
        "AR" -> minAr
        "BOWL" -> minBowl
        else -> minBat
    }

    fun maxFor(role: String): Int = when (role) {
        "WK" -> maxWk
        "BAT" -> maxBat
        "AR" -> maxAr
        "BOWL" -> maxBowl
        else -> maxBat
    }

    fun summaryText(): String =
        "$minWk–$maxWk WK • $minBowl–$maxBowl BOWL • $minAr–$maxAr AR • Rem Anyone"
}

class Engine(val players: JSONArray) {
    val teams = listOf("CSK", "RCB", "MI", "SRH", "KKR", "DC", "GT", "RR", "PBKS", "LSG")

    val teamMeta = mapOf(
        "CSK" to TeamMetadata("CSK", "Chennai Super Kings", 0xFFF9CD05.toInt(), 0xFF1D3C8C.toInt(), 4340, 240),
        "RCB" to TeamMetadata("RCB", "Royal Challengers Bengaluru", 0xFFEC1C24.toInt(), 0xFFD4AF37.toInt(), 1640, 25),
        "MI" to TeamMetadata("MI", "Mumbai Indians", 0xFF004BA0.toInt(), 0xFFD1AB3E.toInt(), 275, 55),
        "SRH" to TeamMetadata("SRH", "Sunrisers Hyderabad", 0xFFF26522.toInt(), 0xFF1A1A1A.toInt(), 2550, 545),
        "KKR" to TeamMetadata("KKR", "Kolkata Knight Riders", 0xFF3A225D.toInt(), 0xFFD4AF37.toInt(), 6430, 45),
        "DC" to TeamMetadata("DC", "Delhi Capitals", 0xFF004C93.toInt(), 0xFFEF1B23.toInt(), 2180, 35),
        "GT" to TeamMetadata("GT", "Gujarat Titans", 0xFF1B2133.toInt(), 0xFFB89752.toInt(), 1290, 195),
        "RR" to TeamMetadata("RR", "Rajasthan Royals", 0xFFEA1A85.toInt(), 0xFF254AA5.toInt(), 1605, 265),
        "PBKS" to TeamMetadata("PBKS", "Punjab Kings", 0xFFDD1F2D.toInt(), 0xFFD4AF37.toInt(), 1150, 350),
        "LSG" to TeamMetadata("LSG", "Lucknow Super Giants", 0xFF0057E2.toInt(), 0xFFFF7A00.toInt(), 2295, 455)
    )

    companion object {
        const val MODE_MEGA_RTM = "Mega Auction (With RTM)"
        const val MODE_MEGA_NO_RTM = "Mega Auction (No RTM)"
        const val MODE_MINI = "Mini Auction (2026 Purse)"
        const val MODE_CLASSIC_11 = "Classic (11 Players)"
        const val MODE_LEGENDS_11 = "Legends (11 Players)"
        const val MODE_CUSTOM = "Custom"

        val ALL_MODES = listOf(
            MODE_MEGA_RTM,
            MODE_MEGA_NO_RTM,
            MODE_MINI,
            MODE_CLASSIC_11,
            MODE_LEGENDS_11,
            MODE_CUSTOM
        )

        val SET_ORDER = listOf("M1", "M2", "BA1", "AL1", "WK1", "FA1", "SP1", "UC1")

        val SET_TITLES = mapOf(
            "M1" to "Marquee Set 1",
            "M2" to "Marquee Set 2",
            "BA1" to "Capped Batters",
            "AL1" to "Capped All-Rounders",
            "WK1" to "Capped Wicketkeepers",
            "FA1" to "Capped Fast Bowlers",
            "SP1" to "Capped Spinners",
            "UC1" to "Uncapped & Emerging"
        )

        fun roleBoundsFor(sqLimit: Int): RoleBounds = when {
            sqLimit <= 11 -> RoleBounds(
                squadSize = sqLimit,
                minWk = 1, maxWk = 2,
                minBowl = 3, maxBowl = 5,
                minAr = 2, maxAr = 3,
                minBat = 0,
                maxBat = maxOf(0, sqLimit - (1 + 3 + 2))
            )
            sqLimit == 25 -> RoleBounds(
                squadSize = 25,
                minWk = 2, maxWk = 4,
                minBowl = 7, maxBowl = 10,
                minAr = 4, maxAr = 7,
                minBat = 0,
                maxBat = 25 - (2 + 7 + 4)
            )
            else -> {
                val minWk = maxOf(1, (sqLimit * 0.08).roundToInt())
                val maxWk = maxOf(minWk + 1, (sqLimit * 0.16).roundToInt())
                val minBowl = maxOf(3, (sqLimit * 0.28).roundToInt())
                val maxBowl = maxOf(minBowl + 2, (sqLimit * 0.40).roundToInt())
                val minAr = maxOf(2, (sqLimit * 0.16).roundToInt())
                val maxAr = maxOf(minAr + 1, (sqLimit * 0.28).roundToInt())
                RoleBounds(sqLimit, minWk, maxWk, 0, maxOf(0, sqLimit - (minWk + minBowl + minAr)), minAr, maxAr, minBowl, maxBowl)
            }
        }
    }

    var state = JSONObject()

    private fun effectiveSetFor(idx: Int, mode: String): String {
        val p = players.getJSONObject(idx)
        val rawSet = p.optString("set", "BA1")
        if (mode == MODE_LEGENDS_11) {
            val r = p.optInt("rating", 85)
            if (r >= 95) return "M1"
            if (rawSet == "M1" || rawSet == "M2" || rawSet == "UC1") {
                return when (p.optString("role")) {
                    "BAT" -> "BA1"
                    "AR" -> "AL1"
                    "WK" -> "WK1"
                    else -> if (p.optString("style").lowercase().contains("spin") || p.optString("style").lowercase().contains("sla") || p.optString("style").lowercase().contains("googly")) "SP1" else "FA1"
                }
            }
        }
        return rawSet
    }

    private fun buildSetRandomQueue(mode: String): Pair<JSONArray, JSONArray> {
        val allIndices = (0 until players.length()).toList()
        val eligible = when (mode) {
            MODE_LEGENDS_11 -> allIndices.filter {
                val p = players.getJSONObject(it)
                p.optBoolean("legend", false) || p.optString("category") == "LEGEND"
            }
            else -> allIndices.filter {
                players.getJSONObject(it).optString("category", "CURRENT") == "CURRENT"
            }
        }

        val capPerSetForClassic = mapOf(
            "M1" to 10, "M2" to 12, "BA1" to 18, "AL1" to 16, "WK1" to 10, "FA1" to 16, "SP1" to 10, "UC1" to 0
        )

        val qIndices = mutableListOf<Int>()
        val qSets = mutableListOf<String>()

        for (setCode in SET_ORDER) {
            var group = eligible.filter { effectiveSetFor(it, mode) == setCode }
            if (mode == MODE_CLASSIC_11) {
                val cap = capPerSetForClassic[setCode] ?: 0
                if (cap <= 0) continue
                group = group.sortedByDescending { players.getJSONObject(it).optInt("rating", 75) }.take(cap)
            }
            val shuffledGroup = group.shuffled()
            for (idx in shuffledGroup) {
                qIndices.add(idx)
                qSets.add(setCode)
            }
        }
        return JSONArray(qIndices) to JSONArray(qSets)
    }

    fun reset(
        budget: Int,
        seconds: Int,
        mode: String,
        code: String,
        customMaxSquad: Int = 25,
        customMaxOverseas: Int = 8,
        customRtm: Boolean = false
    ) {
        val (maxSquad, maxOvs, rtmOn) = when (mode) {
            MODE_MEGA_RTM -> Triple(25, 8, true)
            MODE_MEGA_NO_RTM -> Triple(25, 8, false)
            MODE_MINI -> Triple(25, 8, false)
            MODE_CLASSIC_11 -> Triple(11, 4, false)
            MODE_LEGENDS_11 -> Triple(11, 4, false)
            else -> Triple(customMaxSquad, if (customMaxSquad <= 11) minOf(customMaxOverseas, 4) else customMaxOverseas, customRtm)
        }
        val rtmCount = if (rtmOn) 3 else 0
        val (q, qSets) = buildSetRandomQueue(mode)

        state = JSONObject()
            .put("code", code)
            .put("budget", budget)
            .put("seconds", seconds)
            .put("mode", mode)
            .put("maxSquad", maxSquad)
            .put("maxOverseas", maxOvs)
            .put("rtmEnabled", rtmOn)
            .put("rtmPerTeam", rtmCount)
            .put("phase", "LOBBY")
            .put("index", 0)
            .put("price", 0)
            .put("leader", "")
            .put("left", seconds)
            .put("rev", 0)
            .put("members", JSONObject())
            .put("sales", JSONArray())
            .put("passed", JSONArray())
            .put("bidLog", JSONArray())
            .put("paused", false)
            .put("lastSet", "")
            .put("queue", q)
            .put("queueSets", qSets)
    }

    fun maxSquad(): Int = state.optInt("maxSquad", 25)
    fun maxOverseas(): Int = state.optInt("maxOverseas", 8)
    fun rtmEnabled(): Boolean = state.optBoolean("rtmEnabled", false)
    fun members(): JSONObject = state.optJSONObject("members") ?: JSONObject()

    fun currentSetCode(): String {
        val idx = state.optInt("index", 0)
        val qSets = state.optJSONArray("queueSets")
        if (qSets != null && idx in 0 until qSets.length()) {
            return qSets.optString(idx, "M1")
        }
        return player()?.optString("set", "M1") ?: "M1"
    }

    fun currentSetTitle(): String {
        val sc = currentSetCode()
        return SET_TITLES[sc] ?: player()?.optString("setName", sc) ?: sc
    }

    fun countInSet(setCode: String): Int {
        val qSets = state.optJSONArray("queueSets") ?: return 0
        var c = 0
        for (i in 0 until qSets.length()) {
            if (qSets.optString(i) == setCode) c++
        }
        return c
    }

    fun positionInSet(): Pair<Int, Int> {
        val idx = state.optInt("index", 0)
        val sc = currentSetCode()
        val qSets = state.optJSONArray("queueSets") ?: return 1 to 1
        var pos = 0
        var total = 0
        for (i in 0 until qSets.length()) {
            if (qSets.optString(i) == sc) {
                total++
                if (i <= idx) pos++
            }
        }
        return maxOf(1, pos) to maxOf(1, total)
    }

    fun player(): JSONObject? {
        val idx = state.optJSONArray("queue")?.optInt(state.optInt("index"), -1) ?: -1
        return if (idx in 0 until players.length()) players.optJSONObject(idx) else null
    }

    fun upcomingBySet(): List<UpcomingSetGroup> {
        val q = state.optJSONArray("queue") ?: return emptyList()
        val qSets = state.optJSONArray("queueSets")
        val phase = state.optString("phase", "LOBBY")
        val curIdx = state.optInt("index", 0)
        val startPos = if (phase == "LOBBY" || phase == "SET_INTRO") curIdx else curIdx + 1
        val curSet = currentSetCode()

        val hideOvs = allTeamsOverseasFull()
        val grouped = linkedMapOf<String, MutableList<JSONObject>>()
        for (i in startPos until q.length()) {
            val pIdx = q.optInt(i, -1)
            if (pIdx !in 0 until players.length()) continue
            val pObj = players.getJSONObject(pIdx)
            if (hideOvs && pObj.optString("country", "India") != "India") continue
            val sc = if (qSets != null && i in 0 until qSets.length()) qSets.optString(i, "M1") else pObj.optString("set", "M1")
            grouped.getOrPut(sc) { mutableListOf() }.add(pObj)
        }

        return grouped.entries.map { (sc, list) ->
            UpcomingSetGroup(
                setCode = sc,
                setTitle = SET_TITLES[sc] ?: sc,
                isCurrentSet = (sc == curSet && phase != "LOBBY"),
                // Randomized preview order within each set so actual draw order remains unpredictable!
                players = list.shuffled()
            )
        }
    }

    private fun initialPurseForTeam(team: String): Int {
        return if (state.optString("mode") == MODE_MINI) {
            teamMeta[team]?.preAuctionPurseLakhs ?: state.optInt("budget", 12500)
        } else {
            state.optInt("budget", 12500)
        }
    }

    fun join(id: String, name: String, team: String, isAi: Boolean = false): String? {
        if (members().has(id)) return null
        if (state.optString("phase") != "LOBBY") return "Auction already started"
        if (team !in teams || members().keys().asSequence().any { members().getJSONObject(it).optString("team") == team }) {
            return "Team unavailable"
        }
        members().put(
            id,
            JSONObject()
                .put("name", name.take(30))
                .put("team", team)
                .put("ai", isAi)
                .put("purse", initialPurseForTeam(team))
                .put("rtmLeft", state.optInt("rtmPerTeam", 0))
                .put("squad", JSONArray())
        )
        return null
    }

    fun availableTeams(): List<String> {
        val taken = members().keys().asSequence().map { members().getJSONObject(it).optString("team") }.toSet()
        return teams.filter { it !in taken }
    }

    fun addAiTeams(count: Int): Int {
        val available = availableTeams().take(count.coerceIn(0, 9))
        for (t in available) {
            join("ai_$t", "AI Coach", t, isAi = true)
        }
        return available.size
    }

    fun start(): String? {
        if (state.optString("phase") != "LOBBY") return "Already started"
        if (members().length() < 2) return "Need at least 2 teams (invite friends or add AI rivals)"
        state.put("lastSet", "")
        next(false)
        return null
    }

    fun allTeamsOverseasFull(): Boolean {
        val ovsLimit = maxOverseas()
        val sqLimit = maxSquad()
        val mObj = members()
        val keys = mObj.keys()
        if (!keys.hasNext()) return false
        while (keys.hasNext()) {
            val m = mObj.getJSONObject(keys.next())
            val sq = m.getJSONArray("squad")
            if (sq.length() < sqLimit && overseasCount(sq) < ovsLimit) return false
        }
        return true
    }

    fun next(advance: Boolean = true) {
        val q = state.optJSONArray("queue") ?: JSONArray()
        var idx = state.optInt("index", 0)
        if (advance) idx++

        var skippedOvs = 0
        if (allTeamsOverseasFull()) {
            while (idx < q.length()) {
                val pIdx = q.optInt(idx, -1)
                if (pIdx !in 0 until players.length()) break
                val cand = players.getJSONObject(pIdx)
                if (cand.optString("country", "India") != "India") {
                    skippedOvs++
                    idx++
                } else {
                    break
                }
            }
        }
        state.put("index", idx)
        if (skippedOvs > 0) {
            state.put("autoSkippedOvs", skippedOvs)
        } else {
            state.remove("autoSkippedOvs")
        }

        val p = player()
        if (p == null) {
            state.put("phase", "DONE").put("paused", false)
            return
        }
        val nextSet = currentSetCode()
        val prevSet = state.optString("lastSet", "")
        state.put("price", p.optInt("base"))
            .put("leader", "")
            .put("passed", JSONArray())
            .put("bidLog", JSONArray())
            .remove("rtmTeamId")

        if (nextSet != prevSet) {
            state.put("lastSet", nextSet)
                .put("phase", "SET_INTRO")
                .put("left", 4)
        } else {
            state.put("phase", "LIVE")
                .put("left", state.getInt("seconds"))
        }
    }

    fun beginLiveFromSetIntro() {
        if (state.optString("phase") == "SET_INTRO") {
            state.put("phase", "LIVE").put("left", state.getInt("seconds"))
        }
    }

    fun skipToNextSet() {
        val qSets = state.optJSONArray("queueSets") ?: return
        val curSet = currentSetCode()
        var idx = state.optInt("index", 0)
        while (idx < qSets.length() && qSets.optString(idx) == curSet) {
            idx++
        }
        state.put("index", idx)
        next(false)
    }

    fun nextIncrement(currentPrice: Int, hasLeader: Boolean): Int {
        if (!hasLeader) return 0
        return when {
            currentPrice < 200 -> 10
            currentPrice < 500 -> 25
            currentPrice < 1000 -> 50
            else -> 100
        }
    }

    private fun overseasCount(squad: JSONArray): Int {
        var count = 0
        for (i in 0 until squad.length()) {
            val c = squad.getJSONObject(i).optString("country", "India")
            if (c != "India") count++
        }
        return count
    }

    fun roleBounds(): RoleBounds = roleBoundsFor(maxSquad())

    private fun roleCountsOf(squad: JSONArray): MutableMap<String, Int> {
        val counts = mutableMapOf("WK" to 0, "BAT" to 0, "AR" to 0, "BOWL" to 0)
        for (i in 0 until squad.length()) {
            val r = squad.getJSONObject(i).optString("role", "BAT")
            counts[r] = (counts[r] ?: 0) + 1
        }
        return counts
    }

    private fun canSignPlayer(memberObj: JSONObject, p: JSONObject, price: Int): String? {
        val squad = memberObj.getJSONArray("squad")
        val sqLimit = maxSquad()
        val ovsLimit = maxOverseas()
        if (squad.length() >= sqLimit) return "Squad full ($sqLimit/$sqLimit)"
        val isOverseas = p.optString("country", "India") != "India"
        if (isOverseas && overseasCount(squad) >= ovsLimit) return "Max $ovsLimit overseas players reached"
        if (memberObj.getInt("purse") < price) return "Insufficient purse"

        val bounds = roleBoundsFor(sqLimit)
        val role = p.optString("role", "BAT")
        val counts = roleCountsOf(squad)
        counts[role] = (counts[role] ?: 0) + 1

        // Reserve remaining slots for mandatory minimums (WK, BOWL, AR); remaining slots may be filled by anyone
        val slotsLeftAfter = sqLimit - (squad.length() + 1)
        val missingByRole = listOf("WK", "BOWL", "AR").mapNotNull { r ->
            val need = bounds.minFor(r) - (counts[r] ?: 0)
            if (need > 0) r to need else null
        }
        val mandatoryNeededAfter = missingByRole.sumOf { it.second }
        if (mandatoryNeededAfter > slotsLeftAfter) {
            val missingTxt = missingByRole.joinToString(", ") { "${it.second} ${it.first}" }
            return "Save slot(s) for min $missingTxt ($slotsLeftAfter left)"
        }
        return null
    }

    fun bid(id: String, expected: Int, index: Int, customTargetPrice: Int = 0): String? {
        if (state.optString("phase") != "LIVE" || state.optBoolean("paused")) return "Auction not active"
        if (index != state.getInt("index") || expected != state.getInt("price")) return "Bid changed; try again"
        val m = members().optJSONObject(id) ?: return "Not joined"
        if (state.optString("leader") == id) return "Already leading"
        if ((0 until state.getJSONArray("passed").length()).any { state.getJSONArray("passed").optString(it) == id }) {
            return "You passed on this player"
        }
        val p = player() ?: return "No active player"
        val hasLeader = state.optString("leader").isNotEmpty()
        val minPrice = expected + nextIncrement(expected, hasLeader)
        val price = if (customTargetPrice >= minPrice) customTargetPrice else minPrice
        val signErr = canSignPlayer(m, p, price)
        if (signErr != null) return signErr

        state.put("price", price).put("leader", id).put("left", state.getInt("seconds"))
        val log = state.optJSONArray("bidLog") ?: JSONArray().also { state.put("bidLog", it) }
        log.put(JSONObject().put("team", m.optString("team")).put("price", price))
        while (log.length() > 6) log.remove(0)
        return null
    }

    fun pass(id: String) {
        if (state.optString("phase") == "LIVE" && state.optString("leader") != id && members().has(id)) {
            val passed = state.getJSONArray("passed")
            val already = (0 until passed.length()).any { passed.optString(it) == id }
            if (!already) passed.put(id)
        }
    }

    fun sell() {
        if (state.optString("phase") != "LIVE") return
        val leaderId = state.optString("leader")
        val p = player() ?: return
        val price = state.getInt("price")

        if (rtmEnabled() && leaderId.isNotEmpty()) {
            val prevTeam = p.optString("iplTeam", "")
            val rtmCandidate = members().keys().asSequence().firstOrNull { mid ->
                val mo = members().getJSONObject(mid)
                mid != leaderId &&
                    mo.optString("team") == prevTeam &&
                    mo.optInt("rtmLeft", 0) > 0 &&
                    canSignPlayer(mo, p, price) == null
            }
            if (rtmCandidate != null) {
                val winnerTeam = members().getJSONObject(leaderId).optString("team")
                state.put("phase", "RTM_ASK")
                    .put("rtmTeamId", rtmCandidate)
                    .put("rtmTeamCode", prevTeam)
                    .put("rtmWinnerId", leaderId)
                    .put("rtmWinnerTeam", winnerTeam)
                    .put("rtmPrice", price)
                    .put("left", 10)
                return
            }
        }

        finalizeSale(leaderId, price, usedRtm = false)
    }

    fun rtmRespond(callerId: String, acceptOrUse: Boolean, raisedPrice: Int = 0): String? {
        val phase = state.optString("phase")
        if (state.optBoolean("paused")) return "Auction is paused"
        val p = player() ?: return "No active player"
        val rtmTeamId = state.optString("rtmTeamId")
        val winnerId = state.optString("rtmWinnerId")
        val curPrice = state.optInt("rtmPrice")

        when (phase) {
            "RTM_ASK" -> {
                if (callerId != rtmTeamId) return "Only ${state.optString("rtmTeamCode")} can decide RTM"
                if (!acceptOrUse) {
                    finalizeSale(winnerId, curPrice, usedRtm = false)
                    return null
                }
                val winnerObj = members().optJSONObject(winnerId)
                val minRaise = curPrice + nextIncrement(curPrice, true)
                if (winnerObj != null && canSignPlayer(winnerObj, p, minRaise) == null) {
                    state.put("phase", "RTM_COUNTER").put("left", 10)
                } else {
                    useRtmCard(rtmTeamId)
                    finalizeSale(rtmTeamId, curPrice, usedRtm = true)
                }
                return null
            }
            "RTM_COUNTER" -> {
                if (callerId != winnerId) return "Only ${state.optString("rtmWinnerTeam")} can counter-raise"
                if (!acceptOrUse) {
                    useRtmCard(rtmTeamId)
                    finalizeSale(rtmTeamId, curPrice, usedRtm = true)
                    return null
                }
                val minRaise = curPrice + nextIncrement(curPrice, true)
                val newPrice = if (raisedPrice >= minRaise) raisedPrice else minRaise
                val winnerObj = members().optJSONObject(winnerId) ?: return "Team missing"
                val err = canSignPlayer(winnerObj, p, newPrice)
                if (err != null) return err

                val rtmObj = members().optJSONObject(rtmTeamId)
                if (rtmObj != null && canSignPlayer(rtmObj, p, newPrice) == null) {
                    state.put("rtmPrice", newPrice).put("phase", "RTM_FINAL").put("left", 10)
                } else {
                    finalizeSale(winnerId, newPrice, usedRtm = false)
                }
                return null
            }
            "RTM_FINAL" -> {
                if (callerId != rtmTeamId) return "Only ${state.optString("rtmTeamCode")} can match final price"
                if (acceptOrUse) {
                    val rtmObj = members().optJSONObject(rtmTeamId) ?: return "Team missing"
                    val err = canSignPlayer(rtmObj, p, curPrice)
                    if (err != null) return err
                    useRtmCard(rtmTeamId)
                    finalizeSale(rtmTeamId, curPrice, usedRtm = true)
                } else {
                    finalizeSale(winnerId, curPrice, usedRtm = false)
                }
                return null
            }
            else -> return "Not in RTM phase"
        }
    }

    private fun useRtmCard(memberId: String) {
        val m = members().optJSONObject(memberId) ?: return
        val left = m.optInt("rtmLeft", 0)
        if (left > 0) m.put("rtmLeft", left - 1)
    }

    private fun finalizeSale(buyerId: String, price: Int, usedRtm: Boolean) {
        val p = player() ?: return
        val rating = p.optInt("rating", 75)
        val country = p.optString("country", "India")
        val iplTeam = p.optString("iplTeam", "")
        if (buyerId.isNotEmpty() && members().has(buyerId)) {
            val m = members().getJSONObject(buyerId)
            m.put("purse", m.getInt("purse") - price)
            m.getJSONArray("squad").put(
                JSONObject()
                    .put("name", p.getString("name"))
                    .put("price", price)
                    .put("role", p.getString("role"))
                    .put("rating", rating)
                    .put("country", country)
                    .put("iplTeam", iplTeam)
                    .put("rtm", usedRtm)
            )
        }
        state.getJSONArray("sales").put(
            JSONObject()
                .put("player", p.getString("name"))
                .put("team", members().optJSONObject(buyerId)?.optString("team") ?: "UNSOLD")
                .put("price", if (buyerId.isEmpty()) 0 else price)
                .put("rating", rating)
                .put("role", p.getString("role"))
                .put("country", country)
                .put("rtm", usedRtm)
                .put("set", currentSetCode())
                .put("playerId", state.getJSONArray("queue").getInt(state.getInt("index")))
        )
        state.put("phase", "RESULT").put("left", 3)
    }

    fun finishAuction() {
        val phase = state.optString("phase")
        if (phase == "LIVE" && state.optString("leader").isNotEmpty()) {
            finalizeSale(state.optString("leader"), state.optInt("price"), usedRtm = false)
        } else if (phase == "RTM_ASK" || phase == "RTM_COUNTER" || phase == "RTM_FINAL") {
            finalizeSale(state.optString("rtmWinnerId"), state.optInt("rtmPrice"), usedRtm = false)
        }
        state.put("phase", "DONE").put("paused", false)
    }

    // ==================== AI FRANCHISE BIDDING ENGINE ====================

    private fun aiMaxValuation(aiId: String, m: JSONObject, p: JSONObject): Int {
        val rating = p.optInt("rating", 75)
        val base = p.optInt("base", 30)
        val role = p.optString("role", "BAT")
        val purse = m.optInt("purse", 0)
        val squad = m.optJSONArray("squad") ?: JSONArray()

        val bounds = roleBounds()
        // Reserve at least 30L per remaining open slot so AI can still satisfy role minimums
        val minNeededAfter = maxOf(0, maxSquad() - squad.length() - 1)
        val spendable = purse - (minNeededAfter * 30)
        if (spendable < base) return 0

        val baseVal = when {
            rating >= 95 -> 2100
            rating >= 92 -> 1650
            rating >= 89 -> 1200
            rating >= 86 -> 820
            rating >= 83 -> 520
            rating >= 80 -> 300
            else -> 120
        }
        val purseScale = (purse / 11000.0).coerceIn(0.35, 1.35)
        val roleCount = (0 until squad.length()).count { squad.getJSONObject(it).optString("role") == role }
        val roleMin = bounds.minFor(role)
        val roleMax = bounds.maxFor(role)
        val needMult = when {
            roleCount < roleMin && roleCount == 0 -> 1.30
            roleCount < roleMin -> 1.15
            roleCount >= roleMax - 1 && roleMax > roleMin -> 0.78
            else -> 1.0
        }
        val seed = abs((aiId + p.optString("name")).hashCode() % 31)
        val variance = 0.85 + (seed / 100.0) // 0.85 .. 1.15
        return minOf(spendable, maxOf(base, (baseVal * purseScale * needMult * variance).roundToInt()))
    }

    private fun runAiLiveStep() {
        val p = player() ?: return
        val curLeader = state.optString("leader", "")
        val curPrice = state.optInt("price", 0)
        val idx = state.optInt("index", 0)
        val sec = state.optInt("seconds", 15)
        val left = state.optInt("left", 0)

        // Give humans a clean breath: AI bids at most once every 2s or on opening
        if (curLeader.isNotEmpty() && left > sec - 2) return
        if (curLeader.isEmpty() && left > sec - 1) return
        if (left % 2 == 1 && curLeader.isNotEmpty()) return

        val nextPrice = curPrice + nextIncrement(curPrice, curLeader.isNotEmpty())
        val candidates = members().keys().asSequence()
            .filter { mid ->
                val mo = members().getJSONObject(mid)
                mo.optBoolean("ai", false) &&
                    mid != curLeader &&
                    canSignPlayer(mo, p, nextPrice) == null &&
                    aiMaxValuation(mid, mo, p) >= nextPrice
            }
            .toList()
        if (candidates.isEmpty()) return
        val chosen = candidates.random()
        bid(chosen, curPrice, idx)
    }

    private fun runAiRtmStep(phase: String) {
        if (state.optInt("left", 10) > 8) return
        val p = player() ?: return
        val curPrice = state.optInt("rtmPrice", 0)
        when (phase) {
            "RTM_ASK" -> {
                val rtmId = state.optString("rtmTeamId")
                val m = members().optJSONObject(rtmId) ?: return
                if (!m.optBoolean("ai", false)) return
                val want = aiMaxValuation(rtmId, m, p) >= curPrice
                rtmRespond(rtmId, want)
            }
            "RTM_COUNTER" -> {
                val winId = state.optString("rtmWinnerId")
                val m = members().optJSONObject(winId) ?: return
                if (!m.optBoolean("ai", false)) return
                val minRaise = curPrice + nextIncrement(curPrice, true)
                val want = aiMaxValuation(winId, m, p) >= minRaise && canSignPlayer(m, p, minRaise) == null
                rtmRespond(winId, want, minRaise)
            }
            "RTM_FINAL" -> {
                val rtmId = state.optString("rtmTeamId")
                val m = members().optJSONObject(rtmId) ?: return
                if (!m.optBoolean("ai", false)) return
                val want = aiMaxValuation(rtmId, m, p) >= curPrice && canSignPlayer(m, p, curPrice) == null
                rtmRespond(rtmId, want)
            }
        }
    }

    fun tick(): Boolean {
        if (state.optBoolean("paused")) return false
        val phase = state.optString("phase")
        if (phase !in listOf("SET_INTRO", "LIVE", "RESULT", "RTM_ASK", "RTM_COUNTER", "RTM_FINAL")) return false
        state.put("left", state.getInt("left") - 1)

        if (phase == "LIVE") runAiLiveStep()
        if (phase in listOf("RTM_ASK", "RTM_COUNTER", "RTM_FINAL")) runAiRtmStep(phase)

        // Check if RTM resolved during AI step
        if (state.optString("phase") != phase) return true

        if (state.getInt("left") <= 0) {
            when (phase) {
                "SET_INTRO" -> beginLiveFromSetIntro()
                "LIVE" -> sell()
                "RTM_ASK" -> finalizeSale(state.optString("rtmWinnerId"), state.optInt("rtmPrice"), usedRtm = false)
                "RTM_COUNTER" -> {
                    val rtmId = state.optString("rtmTeamId")
                    useRtmCard(rtmId)
                    finalizeSale(rtmId, state.optInt("rtmPrice"), usedRtm = true)
                }
                "RTM_FINAL" -> finalizeSale(state.optString("rtmWinnerId"), state.optInt("rtmPrice"), usedRtm = false)
                else -> next()
            }
        }
        return true
    }

    fun retryUnsold() {
        if (state.optString("phase") != "DONE") return
        val sales = state.getJSONArray("sales")
        val latest = linkedMapOf<Int, String>()
        for (i in 0 until sales.length()) {
            val s = sales.getJSONObject(i)
            latest[s.getInt("playerId")] = s.getString("team")
        }
        val unsoldIds = latest.filterValues { it == "UNSOLD" }.keys.shuffled()
        if (unsoldIds.isNotEmpty()) {
            val qSets = JSONArray()
            unsoldIds.forEach { qSets.put(players.getJSONObject(it).optString("set", "UC1")) }
            state.put("queue", JSONArray(unsoldIds))
                .put("queueSets", qSets)
                .put("lastSet", "")
                .put("index", 0)
            next(false)
        }
    }

    fun squadAdvisorNotes(st: TeamStanding): List<String> {
        val notes = mutableListOf<String>()
        val b = roleBounds()
        val wk = st.roleCounts["WK"] ?: 0
        val bowl = st.roleCounts["BOWL"] ?: 0
        val ar = st.roleCounts["AR"] ?: 0
        if (wk < b.minWk) notes.add("Need ${b.minWk - wk} more WK (target ${b.minWk}–${b.maxWk})")
        if (bowl < b.minBowl) notes.add("Need ${b.minBowl - bowl} more Bowler(s) (target ${b.minBowl}–${b.maxBowl})")
        if (ar < b.minAr) notes.add("Need ${b.minAr - ar} more All-Rounder(s) (target ${b.minAr}–${b.maxAr})")
        if (notes.isEmpty()) notes.add("Core Mins Met • Remaining: Anyone (${b.summaryText()})")
        if (st.squadSize < minOf(11, maxSquad())) {
            notes.add("Playing XI ${st.squadSize}/11")
        } else if (st.squadSize < maxSquad()) {
            notes.add("Squad ${st.squadSize}/${maxSquad()}")
        }
        return notes
    }

    fun evaluateTeams(): List<TeamStanding> {
        val mObj = members()
        val list = mutableListOf<TeamStanding>()
        val squadBounds = roleBounds()
        val xiBounds = roleBoundsFor(11)
        val keys = mObj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val m = mObj.getJSONObject(id)
            val squad = m.optJSONArray("squad") ?: JSONArray()
            val items = mutableListOf<JSONObject>()
            for (i in 0 until squad.length()) items.add(squad.getJSONObject(i))

            val sortedByRating = items.sortedByDescending { it.optInt("rating", 75) }
            val xi = mutableListOf<JSONObject>()
            val xiRoleCounts = mutableMapOf("WK" to 0, "BAT" to 0, "AR" to 0, "BOWL" to 0)
            var xiOverseas = 0

            fun canAddToXi(p: JSONObject, enforceMax: Boolean): Boolean {
                if (xi.size >= 11 || p in xi) return false
                val isOvs = p.optString("country", "India") != "India"
                if (isOvs && xiOverseas >= 4) return false
                if (enforceMax) {
                    val r = p.optString("role", "BAT")
                    if ((xiRoleCounts[r] ?: 0) >= xiBounds.maxFor(r)) return false
                }
                return true
            }

            fun addToXi(p: JSONObject) {
                xi.add(p)
                val r = p.optString("role", "BAT")
                xiRoleCounts[r] = (xiRoleCounts[r] ?: 0) + 1
                if (p.optString("country", "India") != "India") xiOverseas++
            }

            // Pass 1: satisfy Playing XI minimums (1 WK, 3 BOWL, 2 AR, remaining BAT)
            for (reqRole in listOf("WK", "BOWL", "AR", "BAT")) {
                val targetMin = xiBounds.minFor(reqRole)
                for (p in sortedByRating) {
                    if ((xiRoleCounts[reqRole] ?: 0) >= targetMin) break
                    if (p.optString("role", "BAT") == reqRole && canAddToXi(p, enforceMax = true)) {
                        addToXi(p)
                    }
                }
            }
            // Pass 2: fill remaining XI slots respecting XI role max caps
            for (p in sortedByRating) {
                if (xi.size >= 11) break
                if (canAddToXi(p, enforceMax = true)) addToXi(p)
            }
            // Pass 3: safety fallback if partial squad lacks role coverage
            for (p in sortedByRating) {
                if (xi.size >= 11) break
                if (canAddToXi(p, enforceMax = false)) addToXi(p)
            }

            val squadSum = items.sumOf { it.optInt("rating", 75) }
            val xiSum = xi.sumOf { it.optInt("rating", 75) }
            val xiAvg = if (xi.isNotEmpty()) xiSum.toDouble() / xi.size else 0.0
            val squadAvg = if (items.isNotEmpty()) squadSum.toDouble() / items.size else 0.0

            val xiNames = xi.map { it.optString("name") }.toSet()
            val bench = sortedByRating.filter { it.optString("name") !in xiNames }.take(6)
            val depthBonus = if (bench.isNotEmpty()) (bench.sumOf { it.optInt("rating", 75) } * 0.25).roundToInt() else 0

            val roleCounts = roleCountsOf(squad)
            var totalSpent = 0
            var ovsTotal = 0
            for (p in items) {
                totalSpent += p.optInt("price", 0)
                if (p.optString("country", "India") != "India") ovsTotal++
            }

            val wkC = roleCounts["WK"] ?: 0
            val bowlC = roleCounts["BOWL"] ?: 0
            val arC = roleCounts["AR"] ?: 0
            var balanceBonus = 0
            if (wkC >= squadBounds.minWk) balanceBonus += 25
            if (bowlC >= squadBounds.minBowl) balanceBonus += 25
            if (arC >= squadBounds.minAr) balanceBonus += 25
            if (wkC in squadBounds.minWk..squadBounds.maxWk &&
                bowlC in squadBounds.minBowl..squadBounds.maxBowl &&
                arC in squadBounds.minAr..squadBounds.maxAr
            ) balanceBonus += 25

            val powerScore = xiSum + depthBonus + balanceBonus
            val topPlayer = sortedByRating.firstOrNull()

            list.add(
                TeamStanding(
                    memberId = id,
                    ownerName = m.optString("name"),
                    teamCode = m.optString("team"),
                    isAi = m.optBoolean("ai", false),
                    squadSize = items.size,
                    overseasCount = ovsTotal,
                    rtmLeft = m.optInt("rtmLeft", 0),
                    purseLeft = m.optInt("purse", 0),
                    totalSpent = totalSpent,
                    squadRatingSum = squadSum,
                    xiRatingSum = xiSum,
                    xiAvgRating = xiAvg,
                    squadAvgRating = squadAvg,
                    balanceBonus = balanceBonus,
                    depthBonus = depthBonus,
                    powerScore = powerScore,
                    topPlayerName = topPlayer?.optString("name") ?: "—",
                    topPlayerRating = topPlayer?.optInt("rating", 0) ?: 0,
                    roleCounts = roleCounts,
                    playingXiNames = xiNames
                )
            )
        }
        return list.sortedWith(
            compareByDescending<TeamStanding> { it.powerScore }
                .thenByDescending { it.xiAvgRating }
                .thenByDescending { it.purseLeft }
        )
    }

    fun computeAwards(standings: List<TeamStanding>): AuctionAwards {
        val sales = state.optJSONArray("sales") ?: JSONArray()
        val sold = mutableListOf<JSONObject>()
        for (i in 0 until sales.length()) {
            val s = sales.getJSONObject(i)
            if (s.optString("team") != "UNSOLD" && s.optInt("price", 0) > 0) sold.add(s)
        }
        val mostExp = sold.maxByOrNull { it.optInt("price", 0) }
        val mvp = sold.maxWithOrNull(compareBy<JSONObject> { it.optInt("rating", 0) }.thenBy { it.optInt("price", 0) })
        val bestVal = sold.maxByOrNull {
            val rating = it.optInt("rating", 70).toDouble()
            val cr = maxOf(0.3, it.optInt("price", 30) / 100.0)
            rating / cr
        }
        return AuctionAwards(
            champion = standings.firstOrNull(),
            mostExpensive = mostExp,
            mvpBuy = mvp,
            bestValue = bestVal
        )
    }
}
