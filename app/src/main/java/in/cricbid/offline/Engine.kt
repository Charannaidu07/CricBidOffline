package `in`.cricbid.offline

import org.json.JSONArray
import org.json.JSONObject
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
    val squadSize: Int,
    val overseasCount: Int,
    val purseLeft: Int,
    val totalSpent: Int,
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

    var state = JSONObject()

    private fun buildTieredQueue(quickOnly: Boolean): JSONArray {
        val allIndices = (0 until players.length()).toList()
        val tier1 = allIndices.filter { players.getJSONObject(it).optInt("rating", 75) >= 89 }.shuffled()
        val tier2 = allIndices.filter { players.getJSONObject(it).optInt("rating", 75) in 82..88 }.shuffled()
        val tier3 = allIndices.filter { players.getJSONObject(it).optInt("rating", 75) < 82 }.shuffled()
        val ordered = if (quickOnly) {
            val picked = mutableListOf<Int>()
            val roles = listOf("WK", "BAT", "AR", "BOWL")
            for (r in roles) {
                picked += (tier1 + tier2).filter {
                    players.getJSONObject(it).optString("role") == r && it !in picked
                }.take(6)
            }
            val remaining = (tier1 + tier2 + tier3).filter { it !in picked }
            (picked + remaining).take(minOf(30, players.length()))
        } else {
            tier1 + tier2 + tier3
        }
        return JSONArray(ordered)
    }

    fun reset(budget: Int, seconds: Int, mode: String, code: String) {
        val quick = mode.startsWith("Quick")
        state = JSONObject()
            .put("code", code)
            .put("budget", budget)
            .put("seconds", seconds)
            .put("mode", mode)
            .put("phase", "LOBBY")
            .put("index", 0)
            .put("price", 0)
            .put("leader", "")
            .put("left", seconds)
            .put("rev", 0)
            .put("members", JSONObject())
            .put("sales", JSONArray())
            .put("passed", JSONArray())
            .put("paused", false)
            .put("queue", buildTieredQueue(quick))
    }

    fun members(): JSONObject = state.optJSONObject("members") ?: JSONObject()

    fun player(): JSONObject? {
        val idx = state.optJSONArray("queue")?.optInt(state.optInt("index"), -1) ?: -1
        return if (idx in 0 until players.length()) players.optJSONObject(idx) else null
    }

    private fun initialPurseForTeam(team: String): Int {
        return if (state.optString("mode") == "IPL 2026 Purse") {
            teamMeta[team]?.preAuctionPurseLakhs ?: state.optInt("budget", 12500)
        } else {
            state.optInt("budget", 12500)
        }
    }

    fun join(id: String, name: String, team: String): String? {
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
                .put("purse", initialPurseForTeam(team))
                .put("squad", JSONArray())
        )
        return null
    }

    fun start(): String? {
        if (state.optString("phase") != "LOBBY") return "Already started"
        if (members().length() < 2) return "Need at least two teams"
        next(false)
        return null
    }

    fun next(advance: Boolean = true) {
        if (advance) state.put("index", state.getInt("index") + 1)
        val p = player()
        state.put("phase", if (p == null) "DONE" else "LIVE")
            .put("price", p?.optInt("base") ?: 0)
            .put("leader", "")
            .put("left", state.getInt("seconds"))
            .put("passed", JSONArray())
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

    fun bid(id: String, expected: Int, index: Int): String? {
        if (state.optString("phase") != "LIVE" || state.optBoolean("paused")) return "Auction not active"
        if (index != state.getInt("index") || expected != state.getInt("price")) return "Bid changed; try again"
        val m = members().optJSONObject(id) ?: return "Not joined"
        if (state.optString("leader") == id) return "Already leading"
        if ((0 until state.getJSONArray("passed").length()).any { state.getJSONArray("passed").optString(it) == id }) {
            return "You passed on this player"
        }
        val p = player() ?: return "No active player"
        val squad = m.getJSONArray("squad")
        if (squad.length() >= 25) return "Squad full (25/25)"
        val isOverseas = p.optString("country", "India") != "India"
        if (isOverseas && overseasCount(squad) >= 8) return "Max 8 overseas players reached"
        val hasLeader = state.optString("leader").isNotEmpty()
        val price = expected + nextIncrement(expected, hasLeader)
        if (m.getInt("purse") < price) return "Insufficient purse"
        state.put("price", price).put("leader", id).put("left", state.getInt("seconds"))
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
        val id = state.optString("leader")
        val p = player() ?: return
        val price = state.getInt("price")
        val rating = p.optInt("rating", 75)
        val country = p.optString("country", "India")
        val iplTeam = p.optString("iplTeam", "")
        if (id.isNotEmpty()) {
            val m = members().getJSONObject(id)
            m.put("purse", m.getInt("purse") - price)
            m.getJSONArray("squad").put(
                JSONObject()
                    .put("name", p.getString("name"))
                    .put("price", price)
                    .put("role", p.getString("role"))
                    .put("rating", rating)
                    .put("country", country)
                    .put("iplTeam", iplTeam)
            )
        }
        state.getJSONArray("sales").put(
            JSONObject()
                .put("player", p.getString("name"))
                .put("team", members().optJSONObject(id)?.optString("team") ?: "UNSOLD")
                .put("price", if (id.isEmpty()) 0 else price)
                .put("rating", rating)
                .put("role", p.getString("role"))
                .put("country", country)
                .put("playerId", state.getJSONArray("queue").getInt(state.getInt("index")))
        )
        state.put("phase", "RESULT").put("left", 3)
    }

    fun finishAuction() {
        if (state.optString("phase") == "LIVE" && state.optString("leader").isNotEmpty()) {
            sell()
        }
        state.put("phase", "DONE").put("paused", false)
    }

    fun tick(): Boolean {
        if (state.optBoolean("paused")) return false
        val phase = state.optString("phase")
        if (phase !in listOf("LIVE", "RESULT")) return false
        state.put("left", state.getInt("left") - 1)
        if (state.getInt("left") <= 0) {
            if (phase == "LIVE") sell() else next()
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
        val q = latest.filterValues { it == "UNSOLD" }.keys.toList()
        if (q.isNotEmpty()) {
            state.put("queue", JSONArray(q)).put("index", 0)
            next(false)
        }
    }

    fun evaluateTeams(): List<TeamStanding> {
        val mObj = members()
        val list = mutableListOf<TeamStanding>()
        val keys = mObj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val m = mObj.getJSONObject(id)
            val squad = m.optJSONArray("squad") ?: JSONArray()
            val items = mutableListOf<JSONObject>()
            for (i in 0 until squad.length()) items.add(squad.getJSONObject(i))

            val sortedByRating = items.sortedByDescending { it.optInt("rating", 75) }
            val xi = mutableListOf<JSONObject>()
            var xiOverseas = 0
            for (p in sortedByRating) {
                if (xi.size >= 11) break
                val isOvs = p.optString("country", "India") != "India"
                if (isOvs && xiOverseas >= 4) continue
                xi.add(p)
                if (isOvs) xiOverseas++
            }
            // If fewer than 11 due to overseas cap, fill with remaining players? No, real IPL XI max 4 overseas!
            val xiSum = xi.sumOf { it.optInt("rating", 75) }
            val xiAvg = if (xi.isNotEmpty()) xiSum.toDouble() / xi.size else 0.0
            val squadAvg = if (items.isNotEmpty()) items.sumOf { it.optInt("rating", 75) }.toDouble() / items.size else 0.0

            val xiNames = xi.map { it.optString("name") }.toSet()
            val bench = sortedByRating.filter { it.optString("name") !in xiNames }.take(6)
            val depthBonus = if (bench.isNotEmpty()) (bench.sumOf { it.optInt("rating", 75) } * 0.25).roundToInt() else 0

            val roleCounts = mutableMapOf("WK" to 0, "BAT" to 0, "AR" to 0, "BOWL" to 0)
            var totalSpent = 0
            var ovsTotal = 0
            for (p in items) {
                val r = p.optString("role", "BAT")
                roleCounts[r] = (roleCounts[r] ?: 0) + 1
                totalSpent += p.optInt("price", 0)
                if (p.optString("country", "India") != "India") ovsTotal++
            }

            var balanceBonus = 0
            if ((roleCounts["WK"] ?: 0) >= 1) balanceBonus += 25
            if ((roleCounts["BAT"] ?: 0) >= 3) balanceBonus += 25
            if ((roleCounts["AR"] ?: 0) >= 2) balanceBonus += 25
            if ((roleCounts["BOWL"] ?: 0) >= 3) balanceBonus += 25

            val powerScore = xiSum + depthBonus + balanceBonus
            val topPlayer = sortedByRating.firstOrNull()

            list.add(
                TeamStanding(
                    memberId = id,
                    ownerName = m.optString("name"),
                    teamCode = m.optString("team"),
                    squadSize = items.size,
                    overseasCount = ovsTotal,
                    purseLeft = m.optInt("purse", 0),
                    totalSpent = totalSpent,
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
