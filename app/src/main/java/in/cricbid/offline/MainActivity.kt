package `in`.cricbid.offline

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.*
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.*
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

@Suppress("MissingPermission")
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var engine: Engine
    private lateinit var adapter: BluetoothAdapter
    private var transport: Transport? = null

    private var host = false
    private var active = false
    private var status = ""
    private var name = ""
    private var team = "CSK"
    private var code = ""
    private var remote: BluetoothDevice? = null
    private lateinit var myId: String
    private val prefs by lazy { getSharedPreferences("cricbid", MODE_PRIVATE) }

    // Screen tracking to avoid rebuilding Live Auction UI every 1s tick
    private var currentScreenTag = ""
    private var lastLivePlayerIdx = -1
    private var lastLivePrice = -1
    private var lastLiveLeader = ""

    // Live UI references for smooth in-place tick updates
    private var liveRing: CountdownRingView? = null
    private var livePriceView: TextView? = null
    private var liveLeaderView: TextView? = null
    private var liveBidBtn: Button? = null
    private var livePassBtn: Button? = null
    private var livePauseBtn: Button? = null
    private var liveStatusView: TextView? = null
    private var liveMyPurseView: TextView? = null
    private var liveTeamsContainer: LinearLayout? = null

    private val timer = object : Runnable {
        override fun run() {
            if (host && active && engine.tick()) publish()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = UiTheme.BG_DEEP
        window.navigationBarColor = UiTheme.BG_DEEP

        engine = Engine(JSONArray(assets.open("players.json").bufferedReader().use { it.readText() }))
        myId = prefs.getString("id", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("id", it).apply()
        }

        val a = getSystemService(BluetoothManager::class.java)?.adapter
        if (a == null) {
            Toast.makeText(this, "Bluetooth unavailable on this device", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        adapter = a
        showHome()
        handler.postDelayed(timer, 1000)
    }

    // ==================== PERMISSIONS & BLUETOOTH ====================

    private fun ready(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 31) {
            val perms = arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE
            )
            if (perms.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
                requestPermissions(perms, 1)
                toast("Grant Nearby Devices permissions, then tap again")
                return
            }
        }
        if (!adapter.isEnabled) {
            startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            toast("Enable Bluetooth, then tap again")
            return
        }
        action()
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }

    // ==================== UI BUILDER HELPERS ====================

    private fun dp(v: Int): Int = UiTheme.dp(this, v)

    private fun newStage(tag: String, withCelebration: Boolean = false): Pair<LinearLayout, CelebrationView?> {
        currentScreenTag = tag
        clearLiveRefs()

        val outer = FrameLayout(this).apply {
            setBackgroundColor(UiTheme.BG_DEEP)
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_ALWAYS
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(28))
        }
        scroll.addView(root)
        outer.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val celebration = if (withCelebration) {
            CelebrationView(this).also {
                outer.addView(it, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        } else null

        setContentView(outer)
        return root to celebration
    }

    private fun clearLiveRefs() {
        liveRing = null
        livePriceView = null
        liveLeaderView = null
        liveBidBtn = null
        livePassBtn = null
        livePauseBtn = null
        liveStatusView = null
        liveMyPurseView = null
        liveTeamsContainer = null
    }

    private fun label(
        text: String,
        sizeSp: Float = 15f,
        color: Int = UiTheme.TEXT_PRIMARY,
        bold: Boolean = false,
        center: Boolean = false
    ): TextView = TextView(this).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(color)
        if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        if (center) gravity = Gravity.CENTER_HORIZONTAL
    }

    private fun pill(text: String, bgColor: Int, textColor: Int = Color.WHITE): TextView = TextView(this).apply {
        this.text = text
        textSize = 11.5f
        setTextColor(textColor)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = UiTheme.roundedCard(bgColor, Color.TRANSPARENT, 0, 20, this@MainActivity)
    }

    private fun card(fill: Int = UiTheme.BG_CARD, stroke: Int = UiTheme.BORDER_SUBTLE, radiusDp: Int = 16): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = UiTheme.roundedCard(fill, stroke, 1, radiusDp, this@MainActivity)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = dp(12)
            layoutParams = lp
        }

    private fun actionButton(
        title: String,
        bgColor: Int,
        textColor: Int = Color.WHITE,
        strokeColor: Int = Color.TRANSPARENT,
        onClick: () -> Unit
    ): Button = Button(this).apply {
        text = title
        isAllCaps = false
        textSize = 15f
        setTextColor(textColor)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(16), dp(13), dp(16), dp(13))
        background = UiTheme.roundedCard(bgColor, strokeColor, if (strokeColor == Color.TRANSPARENT) 0 else 1, 14, this@MainActivity)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(10)
        layoutParams = lp
        UiTheme.attachHoverAndPress(this)
        setOnClickListener { onClick() }
    }

    private fun field(hint: String, initial: String = ""): EditText = EditText(this).apply {
        this.hint = hint
        setText(initial)
        setTextColor(UiTheme.TEXT_PRIMARY)
        setHintTextColor(UiTheme.TEXT_MUTED)
        textSize = 15f
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = UiTheme.roundedCard(UiTheme.BG_SURFACE, UiTheme.BORDER_SUBTLE, 1, 12, this@MainActivity)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(10)
        layoutParams = lp
    }

    private fun spinner(items: List<String>, selectedIndex: Int = 0): Spinner = Spinner(this).apply {
        adapter = object : ArrayAdapter<String>(this@MainActivity, android.R.layout.simple_spinner_item, items) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                v.setTextColor(UiTheme.TEXT_PRIMARY)
                v.textSize = 15f
                v.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                return v
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getDropDownView(position, convertView, parent) as TextView
                v.setTextColor(UiTheme.TEXT_PRIMARY)
                v.setBackgroundColor(UiTheme.BG_CARD)
                v.setPadding(dp(14), dp(12), dp(14), dp(12))
                return v
            }
        }
        setSelection(selectedIndex.coerceIn(0, maxOf(0, items.size - 1)))
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = UiTheme.roundedCard(UiTheme.BG_SURFACE, UiTheme.BORDER_SUBTLE, 1, 12, this@MainActivity)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(10)
        layoutParams = lp
    }

    private fun money(lakhs: Int): String = if (lakhs >= 100) {
        "₹%.2f Cr".format(Locale.US, lakhs / 100.0)
    } else {
        "₹$lakhs L"
    }

    private fun moneyCr(lakhs: Int): String = "₹%.2f Cr".format(Locale.US, lakhs / 100.0)

    private fun space(heightDp: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp))
    }

    // ==================== HOME SCREEN ====================

    private fun showHome() {
        active = false
        transport?.close()
        transport = null
        val (root, _) = newStage("HOME")

        // Hero Banner
        val hero = card(UiTheme.BG_CARD, UiTheme.GOLD, 20).apply {
            background = UiTheme.gradientCard(
                intArrayOf(0xFF1A294B.toInt(), 0xFF0E1629.toInt(), 0xFF1A1432.toInt()),
                UiTheme.GOLD, 1, 20, this@MainActivity
            )
            setPadding(dp(18), dp(20), dp(18), dp(20))
        }
        hero.addView(pill("IPL 2026 EDITION • OFFLINE BLUETOOTH", 0x33F5B700, UiTheme.GOLD_LIGHT).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(10) }
        })
        hero.addView(label("CRICBID ARENA", 30f, UiTheme.TEXT_PRIMARY, bold = true))
        hero.addView(label("Real-time Bluetooth IPL Auction • 210 Players • Live Ratings & Winner Engine", 13.5f, UiTheme.TEXT_SECONDARY).apply {
            setPadding(0, dp(4), 0, dp(12))
        })

        val statsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            "210" to "IPL 2026 Players",
            "10" to "Franchises",
            "0 MB" to "Data Needed"
        ).forEachIndexed { idx, (big, sub) ->
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = UiTheme.roundedCard(0x55070B14, UiTheme.BORDER_SUBTLE, 1, 12, this@MainActivity)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < 2) rightMargin = dp(8)
                }
            }
            box.addView(label(big, 17f, UiTheme.GOLD, bold = true, center = true))
            box.addView(label(sub, 11f, UiTheme.TEXT_MUTED, center = true))
            statsRow.addView(box)
        }
        hero.addView(statsRow)
        UiTheme.animateEnter(hero, 0)
        root.addView(hero)

        // Primary Auction Controls
        val playCard = card().apply {
            UiTheme.animateEnter(this, 60)
        }
        playCard.addView(label("MULTIPLAYER AUCTION", 12f, UiTheme.GOLD, bold = true).apply {
            setPadding(0, 0, 0, dp(10))
        })
        playCard.addView(actionButton("Create Auction Room (Host)", UiTheme.EMERALD, Color.BLACK) {
            ready { showSetup(true) }
        })
        playCard.addView(actionButton("Join Auction Room (Client)", UiTheme.CYAN, Color.BLACK) {
            ready { showSetup(false) }
        })
        if (prefs.getString("save", null) != null) {
            playCard.addView(actionButton("Resume Saved Auction", UiTheme.BG_CARD_ALT, UiTheme.GOLD_LIGHT, UiTheme.GOLD) {
                ready {
                    val saved = prefs.getString("save", null) ?: return@ready
                    engine.state = JSONObject(saved)
                    host = true
                    active = true
                    engine.state.put("paused", true)
                    startTransport()
                    transport?.host()
                    publish()
                }
            })
        }
        root.addView(playCard)

        // Explore IPL 2026 Database & Purses
        val exploreCard = card().apply {
            UiTheme.animateEnter(this, 120)
        }
        exploreCard.addView(label("IPL 2026 SCOUTING & PURSES", 12f, UiTheme.CYAN, bold = true).apply {
            setPadding(0, 0, 0, dp(10))
        })
        exploreCard.addView(actionButton("Player Database (210 Players • Stats & Ratings)", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.CYAN) {
            showPlayerDatabase()
        })
        exploreCard.addView(actionButton("IPL 2026 Squads & Current Purses", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.PURPLE) {
            showIplSquads()
        })
        exploreCard.addView(actionButton("Open Bluetooth Settings", UiTheme.BG_SURFACE, UiTheme.TEXT_SECONDARY, UiTheme.BORDER_SUBTLE) {
            startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
        })
        root.addView(exploreCard)
    }

    // ==================== IPL 2026 SQUADS & CURRENT PURSES ====================

    private fun showIplSquads(selectedTeam: String? = null) {
        val (root, _) = newStage("SQUADS")
        root.addView(actionButton("← Back to Home", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) {
            showHome()
        })

        val header = card(UiTheme.BG_CARD, UiTheme.PURPLE, 18)
        header.addView(label("IPL 2026 FRANCHISE PURSES & SQUADS", 19f, UiTheme.TEXT_PRIMARY, bold = true))
        header.addView(label("Tap any franchise to inspect its 2026 roster, current player salaries, ratings, and remaining purse.", 12.5f, UiTheme.TEXT_MUTED).apply {
            setPadding(0, dp(4), 0, 0)
        })
        UiTheme.animateEnter(header, 0)
        root.addView(header)

        val focusTeam = selectedTeam ?: "CSK"

        // Franchise Grid Strip (2 per row)
        engine.teams.chunked(2).forEachIndexed { rowIdx, pair ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(8) }
            }
            pair.forEachIndexed { colIdx, tCode ->
                val meta = engine.teamMeta[tCode]!!
                val isSel = tCode == focusTeam
                val teamPlayers = (0 until engine.players.length()).map { engine.players.getJSONObject(it) }
                    .filter { it.optString("iplTeam") == tCode }
                val avgR = if (teamPlayers.isNotEmpty()) teamPlayers.sumOf { it.optInt("rating") } / teamPlayers.size else 0

                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = UiTheme.roundedCard(
                        if (isSel) UiTheme.BG_CARD_ALT else UiTheme.BG_CARD,
                        if (isSel) meta.primaryColor else UiTheme.BORDER_SUBTLE,
                        if (isSel) 2 else 1,
                        14,
                        this@MainActivity
                    )
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (colIdx == 0) rightMargin = dp(8)
                    }
                    UiTheme.attachHoverAndPress(this)
                    setOnClickListener { showIplSquads(tCode) }
                }
                val topRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                topRow.addView(pill(tCode, meta.primaryColor, if (tCode == "CSK") Color.BLACK else Color.WHITE))
                topRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
                topRow.addView(label("★ $avgR", 12.5f, UiTheme.GOLD, bold = true))
                tile.addView(topRow)
                tile.addView(label("Purse Left: ${money(meta.currentRemainingPurseLakhs)}", 12f, UiTheme.EMERALD, bold = true).apply {
                    setPadding(0, dp(6), 0, dp(2))
                })
                tile.addView(label("Pre-Auction: ${money(meta.preAuctionPurseLakhs)} • ${teamPlayers.size} players", 10.5f, UiTheme.TEXT_MUTED))
                UiTheme.animateEnter(tile, (rowIdx * 35).toLong())
                row.addView(tile)
            }
            root.addView(row)
        }

        // Selected Franchise Roster
        val meta = engine.teamMeta[focusTeam]!!
        val roster = (0 until engine.players.length()).map { engine.players.getJSONObject(it) }
            .filter { it.optString("iplTeam") == focusTeam }
            .sortedByDescending { it.optInt("price") }

        val rosterHeader = card(UiTheme.BG_CARD_ALT, meta.primaryColor, 16)
        rosterHeader.addView(label("${meta.fullName} ($focusTeam)", 18f, UiTheme.TEXT_PRIMARY, bold = true))
        rosterHeader.addView(
            label(
                "2026 Remaining Purse: ${money(meta.currentRemainingPurseLakhs)}  •  Pre-Auction Purse: ${money(meta.preAuctionPurseLakhs)}",
                12.5f,
                UiTheme.GOLD_LIGHT
            ).apply { setPadding(0, dp(4), 0, 0) }
        )
        root.addView(rosterHeader)

        roster.forEachIndexed { idx, p ->
            root.addView(buildPlayerListCard(p, showIplPrice = true, animDelay = minOf(idx * 25L, 250L)))
        }
    }

    // ==================== PLAYER DATABASE (SEARCHABLE & FILTERABLE) ====================

    private fun showPlayerDatabase() {
        val (root, _) = newStage("DB")
        root.addView(actionButton("← Back to Home", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) {
            showHome()
        })

        val header = card(UiTheme.BG_CARD, UiTheme.CYAN, 16)
        header.addView(label("IPL 2026 PLAYER DATABASE", 20f, UiTheme.TEXT_PRIMARY, bold = true))
        header.addView(label("Tap any player card for full career stats, rating tier & auction value.", 12.5f, UiTheme.TEXT_MUTED).apply {
            setPadding(0, dp(4), 0, dp(10))
        })

        val searchBox = field("Search player name, team (CSK, RCB...) or country...")
        header.addView(searchBox)

        var activeRole = "ALL"
        val roleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun refreshList() {
            listContainer.removeAllViews()
            val q = searchBox.text.toString().trim().lowercase(Locale.US)
            val matched = mutableListOf<JSONObject>()
            for (i in 0 until engine.players.length()) {
                val p = engine.players.getJSONObject(i)
                if (activeRole != "ALL" && p.optString("role") != activeRole) continue
                if (q.isNotEmpty()) {
                    val hay = "${p.optString("name")} ${p.optString("iplTeam")} ${p.optString("country")} ${p.optString("style")}".lowercase(Locale.US)
                    if (!hay.contains(q)) continue
                }
                matched.add(p)
            }
            listContainer.addView(label("Showing ${matched.size} players (sorted by Rating)", 12f, UiTheme.TEXT_MUTED).apply {
                setPadding(dp(4), 0, 0, dp(8))
            })
            matched.take(80).forEachIndexed { idx, p ->
                listContainer.addView(buildPlayerListCard(p, showIplPrice = true, animDelay = minOf(idx * 15L, 180L)))
            }
            if (matched.size > 80) {
                listContainer.addView(label("Refine search to view remaining ${matched.size - 80} players.", 12.5f, UiTheme.GOLD_LIGHT, center = true).apply {
                    setPadding(0, dp(10), 0, dp(10))
                })
            }
        }

        val roleButtons = mutableMapOf<String, TextView>()
        listOf("ALL", "BAT", "BOWL", "AR", "WK").forEachIndexed { idx, r ->
            val chip = pill(r, if (r == activeRole) UiTheme.CYAN else UiTheme.BG_SURFACE, if (r == activeRole) Color.BLACK else UiTheme.TEXT_SECONDARY).apply {
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < 4) rightMargin = dp(6)
                }
                UiTheme.attachHoverAndPress(this)
                setOnClickListener {
                    activeRole = r
                    roleButtons.forEach { (k, v) ->
                        val sel = k == activeRole
                        v.background = UiTheme.roundedCard(if (sel) UiTheme.CYAN else UiTheme.BG_SURFACE, UiTheme.BORDER_SUBTLE, 1, 18, this@MainActivity)
                        v.setTextColor(if (sel) Color.BLACK else UiTheme.TEXT_SECONDARY)
                    }
                    refreshList()
                }
            }
            roleButtons[r] = chip
            roleRow.addView(chip)
        }
        header.addView(roleRow)
        root.addView(header)
        root.addView(listContainer)

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { refreshList() }
        })
        refreshList()
    }

    private fun buildPlayerListCard(p: JSONObject, showIplPrice: Boolean, animDelay: Long = 0L): View {
        val rating = p.optInt("rating", 75)
        val iplTeam = p.optString("iplTeam", "CSK")
        val meta = engine.teamMeta[iplTeam]
        val (tierCol, _) = UiTheme.tierColors(rating)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = UiTheme.roundedCard(UiTheme.BG_CARD, UiTheme.BORDER_SUBTLE, 1, 14, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) }
            UiTheme.attachHoverAndPress(this)
            setOnClickListener { showPlayerDetail(p) }
        }

        val avatar = PlayerAvatarView(
            this,
            p.optString("name"),
            p.optString("role"),
            p.optString("country"),
            rating,
            meta?.primaryColor ?: UiTheme.CYAN,
            meta?.accentColor ?: UiTheme.GOLD,
            animateShimmer = false
        ).apply {
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(80)).apply { rightMargin = dp(12) }
        }
        row.addView(avatar)

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(label(p.optString("name"), 15.5f, UiTheme.TEXT_PRIMARY, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        titleRow.addView(pill("★ $rating", 0x33F5B700, tierCol))
        info.addView(titleRow)

        info.addView(label("${p.optString("role")} • ${p.optString("country")} • ${p.optString("style")}", 11.5f, UiTheme.TEXT_MUTED).apply {
            setPadding(0, dp(3), 0, dp(4))
        })

        val metaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (iplTeam.isNotEmpty() && meta != null) {
            metaRow.addView(pill(iplTeam, meta.primaryColor, if (iplTeam == "CSK") Color.BLACK else Color.WHITE).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { rightMargin = dp(8) }
            })
        }
        val priceText = if (showIplPrice && p.optInt("price", 0) > 0) {
            "2026: ${money(p.optInt("price"))}  •  Base: ${money(p.optInt("base"))}"
        } else {
            "Base: ${money(p.optInt("base"))}"
        }
        metaRow.addView(label(priceText, 12f, UiTheme.EMERALD, bold = true))
        info.addView(metaRow)

        row.addView(info)
        if (animDelay > 0) UiTheme.animateEnter(row, animDelay, 12)
        return row
    }

    private fun showPlayerDetail(p: JSONObject) {
        val rating = p.optInt("rating", 75)
        val iplTeam = p.optString("iplTeam", "CSK")
        val meta = engine.teamMeta[iplTeam]
        val (tierCol, tierLight) = UiTheme.tierColors(rating)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setBackgroundColor(UiTheme.BG_SURFACE)
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        top.addView(
            PlayerAvatarView(
                this,
                p.optString("name"),
                p.optString("role"),
                p.optString("country"),
                rating,
                meta?.primaryColor ?: UiTheme.CYAN,
                meta?.accentColor ?: UiTheme.GOLD,
                animateShimmer = true
            ).apply {
                layoutParams = LinearLayout.LayoutParams(dp(96), dp(122)).apply { rightMargin = dp(14) }
            }
        )
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        right.addView(label(p.optString("name"), 20f, UiTheme.TEXT_PRIMARY, bold = true))
        right.addView(label(p.optString("style", p.optString("role")), 13f, UiTheme.TEXT_SECONDARY).apply {
            setPadding(0, dp(3), 0, dp(6))
        })
        right.addView(label("Country: ${p.optString("country")}", 12.5f, UiTheme.TEXT_MUTED))
        right.addView(label("IPL 2026 Team: ${meta?.fullName ?: iplTeam}", 12.5f, UiTheme.CYAN, bold = true).apply {
            setPadding(0, dp(2), 0, dp(6))
        })
        val tierLabel = when {
            rating >= 92 -> "ICONIC ($rating OVR)"
            rating >= 85 -> "MARQUEE ($rating OVR)"
            rating >= 78 -> "PRO ($rating OVR)"
            else -> "EMERGING ($rating OVR)"
        }
        right.addView(pill(tierLabel, 0x33F5B700, tierLight).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        top.addView(right)
        container.addView(top)

        // Price Summary
        val purseBox = card(UiTheme.BG_CARD, tierCol, 12)
        purseBox.addView(
            label(
                "IPL 2026 Salary: ${money(p.optInt("price", p.optInt("base")))}   •   Auction Base: ${money(p.optInt("base"))}",
                13.5f,
                UiTheme.EMERALD,
                bold = true,
                center = true
            )
        )
        container.addView(purseBox)

        // 2x3 Stats Grid
        val stats = listOf(
            "MATCHES" to p.optInt("matches", 0).toString(),
            "RUNS" to p.optInt("runs", 0).toString(),
            "BAT AVG" to "%.1f".format(Locale.US, p.optDouble("avg", 0.0)),
            "STRIKE RATE" to "%.1f".format(Locale.US, p.optDouble("sr", 0.0)),
            "WICKETS" to p.optInt("wickets", 0).toString(),
            "ECONOMY" to "%.1f".format(Locale.US, p.optDouble("econ", 0.0))
        )
        stats.chunked(3).forEach { rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(8) }
            }
            rowItems.forEachIndexed { idx, (k, v) ->
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(10), dp(8), dp(10))
                    background = UiTheme.roundedCard(UiTheme.BG_CARD, UiTheme.BORDER_SUBTLE, 1, 10, this@MainActivity)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx < 2) rightMargin = dp(6)
                    }
                }
                cell.addView(label(v, 16f, UiTheme.TEXT_PRIMARY, bold = true, center = true))
                cell.addView(label(k, 10f, UiTheme.TEXT_MUTED, bold = true, center = true))
                row.addView(cell)
            }
            container.addView(row)
        }

        AlertDialog.Builder(this)
            .setView(container)
            .setPositiveButton("Close", null)
            .show()
    }

    // ==================== AUCTION SETUP & CONNECTION ====================

    private fun showSetup(create: Boolean) {
        val (root, _) = newStage(if (create) "SETUP_CREATE" else "SETUP_JOIN")
        root.addView(actionButton("← Back", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) {
            showHome()
        })

        val form = card(UiTheme.BG_CARD, if (create) UiTheme.EMERALD else UiTheme.CYAN, 18)
        form.addView(label(if (create) "CREATE AUCTION ROOM" else "JOIN AUCTION ROOM", 21f, UiTheme.TEXT_PRIMARY, bold = true))
        form.addView(label(if (create) "Configure rules, purse mode, and open Bluetooth room." else "Select your franchise and connect to a paired host phone.", 12.5f, UiTheme.TEXT_MUTED).apply {
            setPadding(0, dp(4), 0, dp(12))
        })

        form.addView(label("Your Manager Name", 12f, UiTheme.TEXT_SECONDARY, bold = true))
        val nameInput = field("Enter your name", prefs.getString("name", "") ?: "")
        form.addView(nameInput)

        form.addView(label("Select Franchise", 12f, UiTheme.TEXT_SECONDARY, bold = true))
        val teamLabels = engine.teams.map { t ->
            val m = engine.teamMeta[t]!!
            "$t — ${m.fullName} (2026 Purse: ${money(m.preAuctionPurseLakhs)})"
        }
        val teamSpin = spinner(teamLabels, engine.teams.indexOf(team).coerceAtLeast(0))
        form.addView(teamSpin)

        form.addView(label("4-Digit Room Code", 12f, UiTheme.TEXT_SECONDARY, bold = true))
        val codeInput = field("e.g. 4821", if (create) (1000..9999).random().toString() else "")
        form.addView(codeInput)

        var modeSpin: Spinner? = null
        var budgetInput: EditText? = null
        var secondsInput: EditText? = null

        if (create) {
            form.addView(label("Auction Mode & Purse Rule", 12f, UiTheme.TEXT_SECONDARY, bold = true))
            val modes = listOf("Mega (125 Cr)", "Quick (30)", "IPL 2026 Purse", "Custom")
            modeSpin = spinner(modes, 0)
            form.addView(modeSpin)

            form.addView(label("Purse in Crore (for Mega / Quick / Custom)", 12f, UiTheme.TEXT_SECONDARY, bold = true))
            budgetInput = field("Purse in crore", "125")
            form.addView(budgetInput)

            form.addView(label("Bid Countdown (seconds)", 12f, UiTheme.TEXT_SECONDARY, bold = true))
            secondsInput = field("Seconds (5–120)", "15")
            form.addView(secondsInput)
        }

        form.addView(space(6))
        form.addView(
            actionButton(
                if (create) "Open Auction Room" else "Choose Paired Host Phone",
                if (create) UiTheme.EMERALD else UiTheme.CYAN,
                Color.BLACK
            ) {
                name = nameInput.text.toString().trim()
                team = engine.teams[teamSpin.selectedItemPosition]
                code = codeInput.text.toString().trim()
                if (name.isEmpty() || code.length != 4) {
                    toast("Enter your name and a 4-digit room code")
                    return@actionButton
                }
                prefs.edit().putString("name", name).apply()
                if (create) {
                    val b = budgetInput?.text.toString().toIntOrNull()
                    val s = secondsInput?.text.toString().toIntOrNull()
                    if (b == null || b !in 1..1000 || s == null || s !in 5..120) {
                        toast("Enter valid purse (1–1000 Cr) and timer (5–120s)")
                        return@actionButton
                    }
                    val chosenMode = modeSpin!!.selectedItem.toString()
                    engine.reset(b * 100, s, chosenMode, code)
                    engine.join(myId, name, team)
                    host = true
                    active = true
                    lastLivePlayerIdx = -1
                    startTransport()
                    transport?.host()
                    publish()
                } else {
                    chooseHost()
                }
            }
        )
        UiTheme.animateEnter(form, 0)
        root.addView(form)
    }

    private fun chooseHost() {
        val devices = adapter.bondedDevices.toList()
        if (devices.isEmpty()) {
            toast("Pair with host phone in Bluetooth settings first")
            startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Select Paired Host Phone")
            .setItems(devices.map { it.name ?: it.address }.toTypedArray()) { _, i ->
                remote = devices[i]
                host = false
                active = true
                engine.state = JSONObject()
                lastLivePlayerIdx = -1
                connect()
                render()
            }
            .show()
    }

    private fun startTransport() {
        transport?.close()
        transport = Transport(
            adapter,
            { peer, raw ->
                handler.post {
                    if (active) {
                        runCatching { receive(peer, JSONObject(raw)) }
                            .onFailure {
                                peer.send(JSONObject().put("type", "error").put("message", "Invalid message").toString())
                            }
                    }
                }
            },
            { s ->
                handler.post {
                    if (active) {
                        status = s
                        liveStatusView?.text = s
                        if (liveStatusView == null) render()
                    }
                }
            }
        )
    }

    private fun connect() {
        startTransport()
        val d = remote ?: return
        transport?.connect(
            d,
            JSONObject()
                .put("type", "join")
                .put("id", myId)
                .put("name", name)
                .put("team", team)
                .put("code", code)
                .toString()
        )
    }

    private fun receive(peer: Transport.Peer, msg: JSONObject) {
        val type = msg.optString("type")
        if (host) {
            if (type == "join") {
                if (msg.optString("code") != engine.state.optString("code")) {
                    sendError(peer, "Wrong room code")
                    return
                }
                val who = msg.getString("id")
                if (who == myId || transport?.peers?.any { it !== peer && it.id == who } == true) {
                    sendError(peer, "Identity already connected")
                    return
                }
                val err = engine.join(who, msg.getString("name"), msg.getString("team"))
                if (err != null) {
                    sendError(peer, err)
                    return
                }
                peer.id = who
                publish()
            } else if (peer.id.isNotEmpty()) {
                when (type) {
                    "bid" -> {
                        val err = engine.bid(peer.id, msg.getInt("price"), msg.getInt("index"))
                        if (err != null) sendError(peer, err) else publish()
                    }
                    "pass" -> {
                        engine.pass(peer.id)
                        publish()
                    }
                }
            }
        } else {
            when (type) {
                "state" -> {
                    engine.state = msg.getJSONObject("state")
                    render()
                }
                "error" -> toast(msg.optString("message"))
            }
        }
    }

    private fun sendError(peer: Transport.Peer, s: String) {
        peer.send(JSONObject().put("type", "error").put("message", s).toString())
    }

    private fun publish() {
        engine.state.put("rev", engine.state.optInt("rev") + 1)
        prefs.edit().putString("save", engine.state.toString()).apply()
        transport?.broadcast(JSONObject().put("type", "state").put("state", engine.state).toString())
        render()
    }

    private fun sendCommand(type: String) {
        val s = engine.state
        if (host) {
            if (type == "bid") {
                val err = engine.bid(myId, s.getInt("price"), s.getInt("index"))
                if (err != null) toast(err) else publish()
            } else {
                engine.pass(myId)
                publish()
            }
        } else {
            transport?.peers?.firstOrNull()?.send(
                JSONObject()
                    .put("type", type)
                    .put("price", s.optInt("price"))
                    .put("index", s.optInt("index"))
                    .toString()
            )
        }
    }

    // ==================== MAIN AUCTION RENDER ROUTER ====================

    private fun render() {
        if (!active) return
        val s = engine.state
        if (!s.has("members")) {
            renderWaitingForHost()
            return
        }
        val phase = s.optString("phase", "LOBBY")
        val idx = s.optInt("index", 0)

        when (phase) {
            "LOBBY" -> renderLobby()
            "LIVE" -> {
                if (currentScreenTag == "AUCTION_LIVE" && lastLivePlayerIdx == idx && liveRing != null) {
                    updateLiveStageInPlace()
                } else {
                    renderLiveStage()
                }
            }
            "RESULT" -> renderSaleResult()
            "DONE" -> renderWinnerLeaderboard()
            else -> renderLobby()
        }
    }

    private fun renderWaitingForHost() {
        val (root, _) = newStage("WAITING")
        val box = card(UiTheme.BG_CARD, UiTheme.CYAN, 18)
        box.addView(label("CONNECTING TO HOST...", 20f, UiTheme.TEXT_PRIMARY, bold = true, center = true))
        box.addView(label("Room $code • Team $team", 14f, UiTheme.GOLD_LIGHT, center = true).apply {
            setPadding(0, dp(6), 0, dp(6))
        })
        box.addView(label(status.ifEmpty { "Waiting for Bluetooth handshake..." }, 13f, UiTheme.TEXT_MUTED, center = true).apply {
            setPadding(0, 0, 0, dp(12))
        }.also { liveStatusView = it })
        box.addView(actionButton("Reconnect to Host", UiTheme.CYAN, Color.BLACK) { connect() })
        box.addView(actionButton("Cancel & Exit", UiTheme.BG_SURFACE, UiTheme.CRIMSON, UiTheme.CRIMSON) { showHome() })
        root.addView(box)
    }

    private fun renderLobby() {
        val (root, _) = newStage("AUCTION_LOBBY")
        val s = engine.state
        val members = engine.members()

        val header = card(UiTheme.BG_CARD, UiTheme.GOLD, 18)
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(pill("LOBBY • CODE ${s.optString("code", code)}", 0x33F5B700, UiTheme.GOLD_LIGHT))
        topRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        topRow.addView(pill("${members.length()}/10 TEAMS", 0x3338BDF8, UiTheme.CYAN))
        header.addView(topRow)

        header.addView(label("AUCTION ROOM READY", 22f, UiTheme.TEXT_PRIMARY, bold = true).apply {
            setPadding(0, dp(10), 0, dp(2))
        })
        header.addView(label("Mode: ${s.optString("mode")}  •  Timer: ${s.optInt("seconds")}s  •  Pool: ${s.optJSONArray("queue")?.length() ?: 0} Players", 13f, UiTheme.TEXT_SECONDARY))
        if (status.isNotEmpty()) {
            header.addView(label(status, 12f, UiTheme.TEXT_MUTED).apply { setPadding(0, dp(6), 0, 0) })
        }
        UiTheme.animateEnter(header, 0)
        root.addView(header)

        if (host) {
            val hostBox = card(UiTheme.BG_CARD_ALT, UiTheme.EMERALD, 16)
            hostBox.addView(actionButton("START AUCTION NOW", UiTheme.EMERALD, Color.BLACK) {
                val err = engine.start()
                if (err != null) toast(err) else publish()
            })
            hostBox.addView(actionButton("Make Phone Discoverable (120s)", UiTheme.BG_SURFACE, UiTheme.CYAN, UiTheme.CYAN) {
                startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
            })
            root.addView(hostBox)
        } else {
            val waitBox = card(UiTheme.BG_CARD_ALT, UiTheme.CYAN, 14)
            waitBox.addView(label("Waiting for host to start the auction...", 14f, UiTheme.CYAN, bold = true, center = true))
            waitBox.addView(space(8))
            waitBox.addView(actionButton("Reconnect to Host", UiTheme.BG_SURFACE, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) { connect() })
            root.addView(waitBox)
        }

        root.addView(label("JOINED FRANCHISES", 12.5f, UiTheme.GOLD, bold = true).apply {
            setPadding(dp(4), dp(4), 0, dp(8))
        })
        val teamsHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        populateTeamCards(teamsHost)
        root.addView(teamsHost)

        root.addView(space(8))
        root.addView(actionButton("Leave Auction", UiTheme.BG_SURFACE, UiTheme.CRIMSON, UiTheme.CRIMSON) { confirmExit() })
    }

    // ==================== LIVE AUCTION STAGE ====================

    private fun renderLiveStage() {
        val s = engine.state
        val idx = s.optInt("index", 0)
        val p = engine.player() ?: return
        lastLivePlayerIdx = idx
        lastLivePrice = s.optInt("price", 0)
        lastLiveLeader = s.optString("leader", "")

        val (root, _) = newStage("AUCTION_LIVE")
        val queueLen = s.optJSONArray("queue")?.length() ?: 1
        val members = engine.members()
        val me = members.optJSONObject(myId)

        // Top Broadcast Strip
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = UiTheme.roundedCard(UiTheme.BG_CARD, UiTheme.BORDER_SUBTLE, 1, 14, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(10) }
        }
        val topLeft = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        topLeft.addView(label("ROOM ${s.optString("code", code)} • PLAYER ${idx + 1}/$queueLen", 12f, UiTheme.GOLD, bold = true))
        topLeft.addView(
            label(
                if (me != null) "${me.optString("team")} Purse: ${money(me.optInt("purse"))} • ${me.optJSONArray("squad")?.length() ?: 0}/25" else "",
                12.5f,
                UiTheme.EMERALD,
                bold = true
            ).also { liveMyPurseView = it }
        )
        topLeft.addView(label(status, 11f, UiTheme.TEXT_MUTED).also { liveStatusView = it })
        topBar.addView(topLeft)

        val ring = CountdownRingView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64))
            update(s.optInt("left", 15), s.optInt("seconds", 15), s.optBoolean("paused"))
        }.also { liveRing = it }
        topBar.addView(ring)
        root.addView(topBar)

        // Showcase Player Card (Tap for Full Stats)
        val rating = p.optInt("rating", 75)
        val iplTeam = p.optString("iplTeam", "CSK")
        val tMeta = engine.teamMeta[iplTeam]
        val (tierCol, _) = UiTheme.tierColors(rating)

        val stageCard = card(UiTheme.BG_CARD, tierCol, 18).apply {
            background = UiTheme.gradientCard(
                intArrayOf(0xFF1A2540.toInt(), 0xFF10182B.toInt()),
                tierCol, 2, 18, this@MainActivity
            )
            UiTheme.attachHoverAndPress(this)
            setOnClickListener { showPlayerDetail(p) }
        }

        val heroRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heroRow.addView(
            PlayerAvatarView(
                this,
                p.optString("name"),
                p.optString("role"),
                p.optString("country"),
                rating,
                tMeta?.primaryColor ?: UiTheme.CYAN,
                tMeta?.accentColor ?: UiTheme.GOLD,
                animateShimmer = true
            ).apply {
                layoutParams = LinearLayout.LayoutParams(dp(112), dp(144)).apply { rightMargin = dp(14) }
            }
        )

        val pInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        pInfo.addView(label(p.optString("name"), 21f, UiTheme.TEXT_PRIMARY, bold = true))
        pInfo.addView(label(p.optString("style", p.optString("role")), 12.5f, UiTheme.TEXT_SECONDARY).apply {
            setPadding(0, dp(3), 0, dp(6))
        })

        val badgeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (tMeta != null) {
            badgeRow.addView(pill(iplTeam, tMeta.primaryColor, if (iplTeam == "CSK") Color.BLACK else Color.WHITE).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { rightMargin = dp(6) }
            })
        }
        badgeRow.addView(pill("${p.optString("country")}", UiTheme.BG_SURFACE, UiTheme.TEXT_SECONDARY))
        pInfo.addView(badgeRow)

        pInfo.addView(label("Base: ${money(p.optInt("base"))}  •  2026: ${money(p.optInt("price", p.optInt("base")))}", 11.5f, UiTheme.TEXT_MUTED).apply {
            setPadding(0, dp(6), 0, dp(4))
        })
        pInfo.addView(label("Tap card for full career stats ▸", 11f, UiTheme.CYAN, bold = true))
        heroRow.addView(pInfo)
        stageCard.addView(heroRow)

        // Mini Live Stats Strip
        val miniStats = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        val statItems = listOf(
            "OVR" to rating.toString(),
            "MAT" to p.optInt("matches", 0).toString(),
            "RUNS" to p.optInt("runs", 0).toString(),
            "SR" to "%.0f".format(Locale.US, p.optDouble("sr", 0.0)),
            "WKTS" to p.optInt("wickets", 0).toString()
        )
        statItems.forEachIndexed { idxStat, (k, v) ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(6), dp(4), dp(6))
                background = UiTheme.roundedCard(0x66070B14, UiTheme.BORDER_SUBTLE, 1, 10, this@MainActivity)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idxStat < statItems.size - 1) rightMargin = dp(5)
                }
            }
            cell.addView(label(v, 13.5f, if (k == "OVR") tierCol else UiTheme.TEXT_PRIMARY, bold = true, center = true))
            cell.addView(label(k, 9.5f, UiTheme.TEXT_MUTED, bold = true, center = true))
            miniStats.addView(cell)
        }
        stageCard.addView(miniStats)
        UiTheme.animateEnter(stageCard, 0)
        root.addView(stageCard)

        // Live Bid Box
        val bidBox = card(UiTheme.BG_CARD_ALT, UiTheme.GOLD, 16)
        bidBox.addView(label("CURRENT BID", 11f, UiTheme.TEXT_MUTED, bold = true, center = true))
        bidBox.addView(label(money(s.optInt("price")), 32f, UiTheme.GOLD, bold = true, center = true).also {
            livePriceView = it
        })
        bidBox.addView(label("", 14f, UiTheme.TEXT_SECONDARY, bold = true, center = true).apply {
            setPadding(0, dp(2), 0, dp(10))
        }.also { liveLeaderView = it })

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val bidBtn = actionButton("PLACE BID", UiTheme.EMERALD, Color.BLACK) { sendCommand("bid") }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f).apply { rightMargin = dp(8) }
        }.also { liveBidBtn = it }
        val passBtn = actionButton("PASS", UiTheme.BG_SURFACE, UiTheme.CRIMSON, UiTheme.CRIMSON) { sendCommand("pass") }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }.also { livePassBtn = it }
        btnRow.addView(bidBtn)
        btnRow.addView(passBtn)
        bidBox.addView(btnRow)
        root.addView(bidBox)

        // Host Controls
        if (host) {
            val hostBar = card(UiTheme.BG_CARD, UiTheme.BORDER_SUBTLE, 14)
            hostBar.addView(label("HOST CONTROLS", 11f, UiTheme.GOLD, bold = true).apply { setPadding(0, 0, 0, dp(8)) })
            val hRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            hRow.addView(
                actionButton("Hammer / Close", UiTheme.GOLD, Color.BLACK) {
                    engine.sell()
                    publish()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) }
                }
            )
            hRow.addView(
                actionButton(if (s.optBoolean("paused")) "Resume" else "Pause", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) {
                    s.put("paused", !s.optBoolean("paused"))
                    publish()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }.also { livePauseBtn = it }
            )
            hostBar.addView(hRow)
            hostBar.addView(actionButton("Finish Auction & Crown Winner", UiTheme.BG_SURFACE, UiTheme.PURPLE, UiTheme.PURPLE) {
                AlertDialog.Builder(this)
                    .setTitle("Finish Auction Early?")
                    .setMessage("This will finalize bidding and calculate the rating-based Winner Team.")
                    .setPositiveButton("Finish & Show Winner") { _, _ ->
                        engine.finishAuction()
                        publish()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            })
            root.addView(hostBar)
        } else {
            root.addView(actionButton("Reconnect to Host", UiTheme.BG_SURFACE, UiTheme.CYAN, UiTheme.CYAN) { connect() })
        }

        // Participating Teams Strip
        root.addView(label("FRANCHISE STANDINGS (TAP TEAM FOR SQUAD)", 12f, UiTheme.CYAN, bold = true).apply {
            setPadding(dp(4), dp(4), 0, dp(8))
        })
        val teamsHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { liveTeamsContainer = it }
        root.addView(teamsHost)

        root.addView(space(6))
        root.addView(actionButton("Exit to Home", UiTheme.BG_SURFACE, UiTheme.CRIMSON, UiTheme.CRIMSON) { confirmExit() })

        updateLiveStageInPlace()
    }

    private fun updateLiveStageInPlace() {
        val s = engine.state
        val price = s.optInt("price", 0)
        val leaderId = s.optString("leader", "")
        val paused = s.optBoolean("paused")
        val members = engine.members()
        val me = members.optJSONObject(myId)

        liveRing?.update(s.optInt("left", 0), s.optInt("seconds", 15), paused)
        liveStatusView?.text = status
        if (me != null) {
            liveMyPurseView?.text = "${me.optString("team")} Purse: ${money(me.optInt("purse"))} • ${me.optJSONArray("squad")?.length() ?: 0}/25"
        }

        livePriceView?.let { tv ->
            tv.text = money(price)
            if (price != lastLivePrice || leaderId != lastLiveLeader) {
                UiTheme.pulsePop(tv)
                lastLivePrice = price
                lastLiveLeader = leaderId
            }
        }

        val leaderObj = members.optJSONObject(leaderId)
        liveLeaderView?.apply {
            if (paused) {
                text = "AUCTION PAUSED"
                setTextColor(UiTheme.GOLD)
            } else if (leaderObj != null) {
                val lTeam = leaderObj.optString("team")
                text = "Leading: $lTeam (${leaderObj.optString("name")})"
                setTextColor(if (leaderId == myId) UiTheme.EMERALD else UiTheme.CYAN)
            } else {
                text = "No bids yet • Opening at base price"
                setTextColor(UiTheme.TEXT_MUTED)
            }
        }

        val hasLeader = leaderId.isNotEmpty()
        val nextPrice = price + engine.nextIncrement(price, hasLeader)
        val passedArr = s.optJSONArray("passed")
        val iPassed = passedArr != null && (0 until passedArr.length()).any { passedArr.optString(it) == myId }
        val iLead = leaderId == myId

        liveBidBtn?.apply {
            when {
                paused -> {
                    text = "PAUSED"
                    isEnabled = false
                    alpha = 0.55f
                }
                iLead -> {
                    text = "YOU LEAD ✓"
                    isEnabled = false
                    alpha = 0.75f
                }
                iPassed -> {
                    text = "PASSED"
                    isEnabled = false
                    alpha = 0.45f
                }
                else -> {
                    text = "BID ${money(nextPrice)}"
                    isEnabled = true
                    alpha = 1f
                }
            }
        }

        livePassBtn?.apply {
            isEnabled = !paused && !iLead && !iPassed
            alpha = if (isEnabled) 1f else 0.45f
        }

        livePauseBtn?.text = if (paused) "Resume" else "Pause"

        liveTeamsContainer?.let { populateTeamCards(it) }
    }

    private fun populateTeamCards(container: LinearLayout) {
        container.removeAllViews()
        val standings = engine.evaluateTeams()
        standings.forEach { st ->
            val tMeta = engine.teamMeta[st.teamCode]
            val pColor = tMeta?.primaryColor ?: UiTheme.CYAN
            val connected = st.memberId == myId || !host || transport?.peers?.any { it.id == st.memberId } == true

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = UiTheme.roundedCard(
                    if (st.memberId == myId) UiTheme.BG_CARD_ALT else UiTheme.BG_CARD,
                    if (st.memberId == myId) pColor else UiTheme.BORDER_SUBTLE,
                    1,
                    14,
                    this@MainActivity
                )
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(8) }
                UiTheme.attachHoverAndPress(this)
                setOnClickListener { showMemberSquadDialog(st) }
            }

            row.addView(pill(st.teamCode, pColor, if (st.teamCode == "CSK") Color.BLACK else Color.WHITE).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { rightMargin = dp(10) }
            })

            val mid = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            mid.addView(label("${st.ownerName}${if (!connected) " (offline)" else ""}", 14f, UiTheme.TEXT_PRIMARY, bold = true))
            mid.addView(
                label(
                    "Squad ${st.squadSize}/25 (${st.overseasCount}/8 OVS)  •  Power ${st.powerScore}",
                    11.5f,
                    UiTheme.TEXT_MUTED
                )
            )
            row.addView(mid)

            row.addView(label(money(st.purseLeft), 13.5f, UiTheme.EMERALD, bold = true))
            container.addView(row)
        }
    }

    private fun showMemberSquadDialog(st: TeamStanding) {
        val m = engine.members().optJSONObject(st.memberId) ?: return
        val squad = m.optJSONArray("squad") ?: JSONArray()
        val meta = engine.teamMeta[st.teamCode]

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(UiTheme.BG_SURFACE)
        }
        box.addView(label("${meta?.fullName ?: st.teamCode} (${st.ownerName})", 18f, UiTheme.TEXT_PRIMARY, bold = true))
        box.addView(
            label(
                "Purse Left: ${money(st.purseLeft)}  •  Power Score: ${st.powerScore}  •  XI Avg Rating: ${"%.1f".format(Locale.US, st.xiAvgRating)}",
                12.5f,
                UiTheme.GOLD_LIGHT
            ).apply { setPadding(0, dp(4), 0, dp(10)) }
        )

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (squad.length() == 0) {
            list.addView(label("No players bought yet.", 14f, UiTheme.TEXT_MUTED, center = true))
        } else {
            val items = (0 until squad.length()).map { squad.getJSONObject(it) }
                .sortedByDescending { it.optInt("rating", 75) }
            items.forEach { p ->
                val inXi = p.optString("name") in st.playingXiNames
                val itemRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = UiTheme.roundedCard(UiTheme.BG_CARD, if (inXi) UiTheme.EMERALD else UiTheme.BORDER_SUBTLE, 1, 10, this@MainActivity)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = dp(6) }
                }
                itemRow.addView(label(if (inXi) "XI" else "BN", 10.5f, if (inXi) UiTheme.EMERALD else UiTheme.TEXT_MUTED, bold = true).apply {
                    setPadding(0, 0, dp(8), 0)
                })
                itemRow.addView(label("${p.optString("name")} (${p.optString("role")})", 13.5f, UiTheme.TEXT_PRIMARY, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                itemRow.addView(label("★${p.optInt("rating", 75)}  •  ${money(p.optInt("price"))}", 12.5f, UiTheme.GOLD, bold = true))
                list.addView(itemRow)
            }
        }
        scroll.addView(list)
        box.addView(scroll)

        AlertDialog.Builder(this)
            .setView(box)
            .setPositiveButton("Close", null)
            .show()
    }

    // ==================== SALE RESULT HAMMER ANIMATION ====================

    private fun renderSaleResult() {
        val s = engine.state
        val sales = s.getJSONArray("sales")
        val last = sales.getJSONObject(sales.length() - 1)
        val soldTeam = last.optString("team", "UNSOLD")
        val isSold = soldTeam != "UNSOLD"
        val tMeta = engine.teamMeta[soldTeam]

        val (root, celebration) = newStage("AUCTION_RESULT", withCelebration = isSold)
        if (isSold && tMeta != null) {
            celebration?.burst(intArrayOf(tMeta.primaryColor, tMeta.accentColor, UiTheme.GOLD, Color.WHITE))
        }

        val banner = card(UiTheme.BG_CARD, if (isSold) (tMeta?.primaryColor ?: UiTheme.EMERALD) else UiTheme.CRIMSON, 20).apply {
            setPadding(dp(20), dp(28), dp(20), dp(28))
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val stamp = pill(
            if (isSold) "HAMMER DOWN • SOLD!" else "UNSOLD",
            if (isSold) UiTheme.EMERALD else UiTheme.CRIMSON,
            if (isSold) Color.BLACK else Color.WHITE
        ).apply {
            textSize = 16f
            setPadding(dp(18), dp(8), dp(18), dp(8))
            scaleX = 1.9f
            scaleY = 1.9f
            rotation = -6f
            animate().scaleX(1f).scaleY(1f).rotation(0f)
                .setDuration(420)
                .setInterpolator(OvershootInterpolator(2.0f))
                .start()
        }
        banner.addView(stamp)

        banner.addView(space(16))
        banner.addView(label(last.optString("player"), 26f, UiTheme.TEXT_PRIMARY, bold = true, center = true))
        banner.addView(label("${last.optString("role")} • ★ ${last.optInt("rating", 75)} Rating", 14f, UiTheme.TEXT_SECONDARY, center = true).apply {
            setPadding(0, dp(4), 0, dp(12))
        })

        if (isSold) {
            banner.addView(label(tMeta?.fullName ?: soldTeam, 18f, tMeta?.primaryColor ?: UiTheme.GOLD, bold = true, center = true))
            banner.addView(label(money(last.optInt("price")), 34f, UiTheme.GOLD, bold = true, center = true).apply {
                setPadding(0, dp(4), 0, 0)
            })
        } else {
            banner.addView(label("Added to Unsold Pool (can be retried at the end)", 13f, UiTheme.TEXT_MUTED, center = true))
        }

        root.addView(banner)
    }

    // ==================== END-OF-AUCTION WINNER & LEADERBOARD ====================

    private fun renderWinnerLeaderboard() {
        val standings = engine.evaluateTeams()
        val awards = engine.computeAwards(standings)
        val champ = awards.champion
        val champMeta = champ?.let { engine.teamMeta[it.teamCode] }

        val (root, celebration) = newStage("AUCTION_DONE", withCelebration = champ != null)
        if (champ != null && champMeta != null) {
            celebration?.burst(intArrayOf(champMeta.primaryColor, champMeta.accentColor, UiTheme.GOLD, UiTheme.EMERALD, Color.WHITE))
        }

        // Champion Trophy Card
        val hero = card(UiTheme.BG_CARD, UiTheme.GOLD, 20).apply {
            background = UiTheme.gradientCard(
                intArrayOf(0xFF2B2108.toInt(), 0xFF131C31.toInt(), 0xFF0A1020.toInt()),
                UiTheme.GOLD, 2, 20, this@MainActivity
            )
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(22), dp(18), dp(22))
        }
        hero.addView(pill("AUCTION CHAMPION • RATING WINNER", 0x44F5B700, UiTheme.GOLD_LIGHT))
        hero.addView(space(10))
        if (champ != null) {
            hero.addView(label("🏆 ${champMeta?.fullName ?: champ.teamCode}", 24f, UiTheme.GOLD, bold = true, center = true))
            hero.addView(label("Manager: ${champ.ownerName}", 15f, UiTheme.TEXT_PRIMARY, bold = true, center = true).apply {
                setPadding(0, dp(4), 0, dp(10))
            })
            val metrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            listOf(
                champ.powerScore.toString() to "Power Score",
                "%.1f".format(Locale.US, champ.xiAvgRating) to "XI Avg OVR",
                "${champ.squadSize}" to "Players",
                money(champ.purseLeft) to "Purse Left"
            ).forEachIndexed { idx, (v, k) ->
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                    background = UiTheme.roundedCard(0x77070B14, UiTheme.GOLD, 1, 10, this@MainActivity)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx < 3) rightMargin = dp(6)
                    }
                }
                box.addView(label(v, 14.5f, UiTheme.GOLD_LIGHT, bold = true, center = true))
                box.addView(label(k, 10f, UiTheme.TEXT_MUTED, center = true))
                metrics.addView(box)
            }
            hero.addView(metrics)
            hero.addView(
                label(
                    "Scoring: Top 11 Playing XI Rating (max 4 OVS) + Bench Depth + Role Balance (+25 each for WK, 3 BAT, 2 AR, 3 BOWL)",
                    11f,
                    UiTheme.TEXT_MUTED,
                    center = true
                ).apply { setPadding(0, dp(10), 0, 0) }
            )
        } else {
            hero.addView(label("AUCTION COMPLETED", 22f, UiTheme.TEXT_PRIMARY, bold = true, center = true))
        }
        UiTheme.animateEnter(hero, 0)
        root.addView(hero)

        // Tournament Awards
        if (awards.mvpBuy != null || awards.mostExpensive != null || awards.bestValue != null) {
            val awardsCard = card(UiTheme.BG_CARD, UiTheme.CYAN, 16).apply {
                UiTheme.animateEnter(this, 80)
            }
            awardsCard.addView(label("TOURNAMENT AWARDS", 12f, UiTheme.CYAN, bold = true).apply { setPadding(0, 0, 0, dp(8)) })
            awards.mvpBuy?.let {
                awardsCard.addView(label("⭐ Highest Rated Buy: ${it.optString("player")} (★${it.optInt("rating")}) → ${it.optString("team")}", 13f, UiTheme.GOLD_LIGHT))
            }
            awards.mostExpensive?.let {
                awardsCard.addView(label("💎 Most Expensive: ${it.optString("player")} (${money(it.optInt("price"))}) → ${it.optString("team")}", 13f, UiTheme.EMERALD).apply {
                    setPadding(0, dp(4), 0, dp(4))
                })
            }
            awards.bestValue?.let {
                awardsCard.addView(label("🔥 Best Value Steal: ${it.optString("player")} (★${it.optInt("rating")} for ${money(it.optInt("price"))}) → ${it.optString("team")}", 13f, UiTheme.TEXT_PRIMARY))
            }
            root.addView(awardsCard)
        }

        // Ranked Standings
        root.addView(label("FINAL CHAMPIONSHIP STANDINGS (TAP TEAM FOR PLAYING XI)", 12f, UiTheme.GOLD, bold = true).apply {
            setPadding(dp(4), dp(4), 0, dp(8))
        })
        standings.forEachIndexed { idx, st ->
            val meta = engine.teamMeta[st.teamCode]
            val pColor = meta?.primaryColor ?: UiTheme.CYAN
            val row = card(if (idx == 0) UiTheme.BG_CARD_ALT else UiTheme.BG_CARD, if (idx == 0) UiTheme.GOLD else UiTheme.BORDER_SUBTLE, 14).apply {
                UiTheme.attachHoverAndPress(this)
                UiTheme.animateEnter(this, minOf(120L + idx * 50L, 400L))
                setOnClickListener { showMemberSquadDialog(st) }
            }
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(label("#${idx + 1}", 18f, if (idx == 0) UiTheme.GOLD else UiTheme.TEXT_MUTED, bold = true).apply {
                setPadding(0, 0, dp(10), 0)
            })
            top.addView(pill(st.teamCode, pColor, if (st.teamCode == "CSK") Color.BLACK else Color.WHITE).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { rightMargin = dp(10) }
            })
            top.addView(label(st.ownerName, 15.5f, UiTheme.TEXT_PRIMARY, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            top.addView(label("${st.powerScore} PTS", 16f, if (idx == 0) UiTheme.GOLD else UiTheme.EMERALD, bold = true))
            row.addView(top)

            row.addView(
                label(
                    "XI Sum: ${st.xiRatingSum} (Avg ${"%.1f".format(Locale.US, st.xiAvgRating)}) • Balance: +${st.balanceBonus} • Depth: +${st.depthBonus}",
                    11.5f,
                    UiTheme.TEXT_SECONDARY
                ).apply { setPadding(0, dp(6), 0, dp(2)) }
            )
            row.addView(
                label(
                    "WK:${st.roleCounts["WK"]} BAT:${st.roleCounts["BAT"]} AR:${st.roleCounts["AR"]} BOWL:${st.roleCounts["BOWL"]} • Star: ${st.topPlayerName} (★${st.topPlayerRating}) • Left: ${money(st.purseLeft)}",
                    11f,
                    UiTheme.TEXT_MUTED
                )
            )
            root.addView(row)
        }

        if (host) {
            root.addView(actionButton("Retry Unsold Players", UiTheme.CYAN, Color.BLACK) {
                engine.retryUnsold()
                publish()
            })
        }
        root.addView(actionButton("Back to Home", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) {
            showHome()
        })
    }

    private fun confirmExit() {
        AlertDialog.Builder(this)
            .setMessage("Leave auction? Host progress is saved locally.")
            .setPositiveButton("Leave") { _, _ -> showHome() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        transport?.close()
        super.onDestroy()
    }
}
