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
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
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
    private var availableJoinTeams: List<String>? = null
    private var joinedRoomMode = ""
    private var joinedRoomSquadSize = 25
    private lateinit var myId: String
    private val prefs by lazy { getSharedPreferences("cricbid", MODE_PRIVATE) }

    // Screen tracking to avoid rebuilding Live / Set Intro UI every 1s tick
    private var currentScreenTag = ""
    private var lastLivePlayerIdx = -1
    private var lastLivePrice = -1
    private var lastLiveLeader = ""

    // Live UI references for smooth in-place tick updates
    private var liveRing: CountdownRingView? = null
    private var liveDot: LiveDotView? = null
    private var livePriceView: TextView? = null
    private var liveLeaderView: TextView? = null
    private var liveBidBtn: Button? = null
    private var livePassBtn: Button? = null
    private var livePauseBtn: Button? = null
    private var liveStatusView: TextView? = null
    private var liveMyPurseView: TextView? = null
    private var liveRoleBarView: TextView? = null
    private var liveTeamsContainer: LinearLayout? = null
    private var liveBidTickerRow: LinearLayout? = null
    private var liveJumpRow: LinearLayout? = null
    private var lobbyPeerBadge: TextView? = null

    private val timer = object : Runnable {
        override fun run() {
            if (host && active && engine.tick()) publish()
            handler.postDelayed(this, 1000)
        }
    }

    @Suppress("DEPRECATION")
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

    // ==================== RATING VISIBILITY RULE ====================

    private fun isRatingVisible(): Boolean {
        if (!active) return true
        return engine.state.optString("phase", "LOBBY") == "DONE"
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

    // ==================== UI BUILDER PRIMITIVES ====================

    private fun dp(v: Int): Int = UiTheme.dp(this, v)

    private fun newStage(tag: String, withCelebration: Boolean = false): Pair<LinearLayout, CelebrationView?> {
        currentScreenTag = tag
        clearLiveRefs()

        val outer = FrameLayout(this).apply {
            setBackgroundColor(UiTheme.BG_DEEP)
        }
        outer.addView(
            PremiumBackdropView(this),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_ALWAYS
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(36), dp(16), dp(28))
        }
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION")
            val topPad = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.systemBars()).top
            } else {
                insets.systemWindowInsetTop
            }
            @Suppress("DEPRECATION")
            val botPad = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.systemBars()).bottom
            } else {
                insets.systemWindowInsetBottom
            }
            root.setPadding(dp(16), topPad + dp(12), dp(16), botPad + dp(24))
            insets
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
        liveDot = null
        livePriceView = null
        liveLeaderView = null
        liveBidBtn = null
        livePassBtn = null
        livePauseBtn = null
        liveStatusView = null
        liveMyPurseView = null
        liveTeamsContainer = null
        liveBidTickerRow = null
        liveJumpRow = null
        lobbyPeerBadge = null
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
        textSize = 11f
        setTextColor(textColor)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        background = UiTheme.roundedCard(bgColor, Color.TRANSPARENT, 0, 20, this@MainActivity)
    }

    private fun card(fill: Int = UiTheme.BG_CARD, stroke: Int = UiTheme.BORDER_SUBTLE, radiusDp: Int = 18): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(15), dp(15), dp(15))
            background = UiTheme.glassCard(fill, stroke, 1, radiusDp, this@MainActivity)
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
        textSize = 14.5f
        setTextColor(textColor)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setPadding(dp(14), dp(13), dp(14), dp(13))
        background = when (bgColor) {
            UiTheme.EMERALD -> UiTheme.gradientButton(0xFF10E88A.toInt(), 0xFF00BFA5.toInt(), strokeColor, 14, this@MainActivity)
            UiTheme.CYAN -> UiTheme.gradientButton(0xFF29B6F6.toInt(), 0xFF0284C7.toInt(), strokeColor, 14, this@MainActivity)
            UiTheme.GOLD -> UiTheme.gradientButton(0xFFFFB800.toInt(), 0xFFD97706.toInt(), strokeColor, 14, this@MainActivity)
            else -> UiTheme.roundedCard(bgColor, strokeColor, if (strokeColor == Color.TRANSPARENT) 0 else 1, 14, this@MainActivity)
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = dp(10)
        layoutParams = lp
        UiTheme.attachHoverAndPress(
            this,
            hoverGlowColor = if (strokeColor != Color.TRANSPARENT) strokeColor else UiTheme.GOLD,
            normalStrokeColor = if (strokeColor != Color.TRANSPARENT) strokeColor else Color.TRANSPARENT
        )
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
                v.textSize = 14.5f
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

    private fun space(heightDp: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp))
    }

    private fun avatarFor(p: JSONObject, shimmer: Boolean, showRating: Boolean = isRatingVisible()): PlayerAvatarView {
        val iplTeam = p.optString("iplTeam", "CSK")
        val meta = engine.teamMeta[iplTeam]
        return PlayerAvatarView(
            context = this,
            playerName = p.optString("name"),
            role = p.optString("role"),
            country = p.optString("country"),
            rating = p.optInt("rating", 75),
            teamPrimary = meta?.primaryColor ?: UiTheme.CYAN,
            teamAccent = meta?.accentColor ?: UiTheme.GOLD,
            animateShimmer = shimmer,
            jerseyNum = p.optInt("jersey", 7),
            look = p.optString("look", "CLASSIC_CAP"),
            isLegend = p.optBoolean("legend", false),
            showRating = showRating
        )
    }

    // ==================== REDESIGNED STUDIO HOME SCREEN ====================

    private fun showHome() {
        active = false
        transport?.close()
        transport = null
        val (root, _) = newStage("HOME")

        val totalPlayers = engine.players.length()
        val legendCount = (0 until totalPlayers).count { engine.players.getJSONObject(it).optBoolean("legend", false) }
        val cachedPhotos = PhotoCache.cachedCount(this, engine.players)

        // Studio Hero Card
        val hero = card(UiTheme.BG_CARD, UiTheme.GOLD, 22).apply {
            background = UiTheme.gradientCard(
                intArrayOf(0xFF192444.toInt(), 0xFF0C1224.toInt(), 0xFF1A1128.toInt()),
                UiTheme.GOLD, 1, 22, this@MainActivity
            )
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        brandRow.addView(
            LogoEmblemView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(84), dp(84)).apply { rightMargin = dp(14) }
                UiTheme.attachHoverAndPress(this, hoverGlowColor = UiTheme.GOLD_LIGHT)
                setOnClickListener { UiTheme.pulsePop(this) }
            }
        )
        val brandCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        brandCol.addView(pill("AUCTION STUDIO • IPL 2026", 0x33FFB800, UiTheme.GOLD_LIGHT).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6)
            }
        })
        brandCol.addView(label("CRICBID OFFLINE", 24f, UiTheme.TEXT_PRIMARY, bold = true))
        brandCol.addView(label("Team Avg/Total revealed after bids • Player ratings secret", 11.5f, UiTheme.CYAN, bold = true))
        brandRow.addView(brandCol)
        hero.addView(brandRow)

        val statsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            totalPlayers.toString() to "Players Pool",
            legendCount.toString() to "Legends & Icons",
            "8 Sets" to "Random Draw"
        ).forEachIndexed { idx, (big, sub) ->
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = UiTheme.roundedCard(0x5505070E, UiTheme.BORDER_SUBTLE, 1, 12, this@MainActivity)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < 2) rightMargin = dp(8)
                }
            }
            box.addView(label(big, 16.5f, UiTheme.GOLD, bold = true, center = true))
            box.addView(label(sub, 10.5f, UiTheme.TEXT_MUTED, center = true))
            statsRow.addView(box)
        }
        hero.addView(statsRow)
        UiTheme.animateEnter(hero, 0)
        root.addView(hero)

        // Arena Launch Deck (2-Column Host / Join + 1-Tap Solo AI)
        val playDeck = card(UiTheme.BG_CARD, UiTheme.BORDER_SUBTLE, 20).apply {
            UiTheme.animateEnter(this, 50)
        }
        playDeck.addView(label("ENTER AUCTION ARENA", 11.5f, UiTheme.GOLD, bold = true).apply {
            setPadding(0, 0, 0, dp(10))
        })

        val dualRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        val hostTile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = UiTheme.gradientButton(0xFF10E88A.toInt(), 0xFF00BFA5.toInt(), Color.TRANSPARENT, 16, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) }
            UiTheme.attachHoverAndPress(this, hoverGlowColor = UiTheme.EMERALD, normalStrokeColor = Color.TRANSPARENT)
            setOnClickListener { ready { showSetup(create = true, soloPreset = false) } }
        }
        hostTile.addView(label("HOST ROOM", 15f, Color.BLACK, bold = true))
        hostTile.addView(label("Create & Invite", 11.5f, 0xCC000000.toInt(), bold = true))
        dualRow.addView(hostTile)

        val joinTile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = UiTheme.gradientButton(0xFF29B6F6.toInt(), 0xFF0284C7.toInt(), Color.TRANSPARENT, 16, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            UiTheme.attachHoverAndPress(this, hoverGlowColor = UiTheme.CYAN, normalStrokeColor = Color.TRANSPARENT)
            setOnClickListener { ready { showSetup(create = false, soloPreset = false) } }
        }
        joinTile.addView(label("JOIN ROOM", 15f, Color.BLACK, bold = true))
        joinTile.addView(label("Bluetooth Pair", 11.5f, 0xCC000000.toInt(), bold = true))
        dualRow.addView(joinTile)
        playDeck.addView(dualRow)

        playDeck.addView(actionButton("Play Solo vs AI Franchises (No 2nd Phone Needed)", UiTheme.GOLD, Color.BLACK) {
            showSetup(create = true, soloPreset = true)
        })

        if (prefs.getString("save", null) != null) {
            playDeck.addView(actionButton("Resume Saved Hosted Auction", UiTheme.BG_CARD_ALT, UiTheme.GOLD_LIGHT, UiTheme.GOLD) {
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
        root.addView(playDeck)

        // Horizontal IPL 2026 Franchise Strip
        root.addView(label("IPL 2026 FRANCHISES & CURRENT PURSES (TAP TO INSPECT)", 11.5f, UiTheme.CYAN, bold = true).apply {
            setPadding(dp(4), dp(2), 0, dp(8))
        })
        val stripScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }
        val stripRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        engine.teams.forEachIndexed { idx, tCode ->
            val m = engine.teamMeta[tCode]!!
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = UiTheme.glassCard(UiTheme.BG_CARD, m.primaryColor, 1, 14, this@MainActivity)
                layoutParams = LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (idx < engine.teams.lastIndex) rightMargin = dp(8)
                }
                UiTheme.attachHoverAndPress(this, hoverGlowColor = m.primaryColor, normalStrokeColor = m.primaryColor)
                setOnClickListener { showIplSquads(tCode) }
            }
            chip.addView(pill(tCode, m.primaryColor, if (tCode == "CSK") Color.BLACK else Color.WHITE))
            chip.addView(label(money(m.currentRemainingPurseLakhs), 11.5f, UiTheme.EMERALD, bold = true, center = true).apply {
                setPadding(0, dp(5), 0, 0)
            })
            stripRow.addView(chip)
        }
        stripScroll.addView(stripRow)
        UiTheme.animateEnter(stripScroll, 80)
        root.addView(stripScroll)

        // 2x2 Scouting Grid
        val scoutCard = card().apply { UiTheme.animateEnter(this, 120) }
        scoutCard.addView(label("SCOUTING & TOOLS", 11.5f, UiTheme.PURPLE, bold = true).apply {
            setPadding(0, 0, 0, dp(10))
        })
        val scoutPairs = listOf(
            Triple("Player Database", "$totalPlayers Players • Stats", UiTheme.CYAN) to { showPlayerDatabase() },
            Triple("Compare Players", "Head-to-Head Stats", UiTheme.EMERALD) to { showComparePicker() },
            Triple("IPL 2026 Purses", "10 Squads & Salaries", UiTheme.PURPLE) to { showIplSquads() },
            Triple("Sync Photos", "$cachedPhotos/$totalPlayers Cached", UiTheme.GOLD) to { startPhotoPreload() }
        )
        scoutPairs.chunked(2).forEach { pair ->
            val gRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                }
            }
            pair.forEachIndexed { idx, (meta, act) ->
                val (tTitle, tSub, tCol) = meta
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    background = UiTheme.glassCard(UiTheme.BG_CARD_ALT, tCol, 1, 14, this@MainActivity)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx == 0) rightMargin = dp(8)
                    }
                    UiTheme.attachHoverAndPress(this, hoverGlowColor = tCol, normalStrokeColor = tCol)
                    setOnClickListener { act() }
                }
                tile.addView(label(tTitle, 14f, UiTheme.TEXT_PRIMARY, bold = true))
                tile.addView(label(tSub, 11f, tCol, bold = true).apply { setPadding(0, dp(3), 0, 0) })
                gRow.addView(tile)
            }
            scoutCard.addView(gRow)
        }
        scoutCard.addView(actionButton("Open Bluetooth Settings", UiTheme.BG_SURFACE, UiTheme.TEXT_SECONDARY, UiTheme.BORDER_SUBTLE) {
            startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
        })
        root.addView(scoutCard)
    }

    // ==================== IPL 2026 SQUADS & CURRENT PURSES ====================

    private fun showIplSquads(selectedTeam: String? = null) {
        val (root, _) = newStage("SQUADS")
        root.addView(actionButton("← Back to Home", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) {
            showHome()
        })

        val header = card(UiTheme.BG_CARD, UiTheme.PURPLE, 18)
        header.addView(label("IPL 2026 FRANCHISE PURSES & SQUADS", 19f, UiTheme.TEXT_PRIMARY, bold = true))
        header.addView(label("Tap any franchise to inspect its 2026 roster, current salaries, ratings, and remaining purse.", 12.5f, UiTheme.TEXT_MUTED).apply {
            setPadding(0, dp(4), 0, 0)
        })
        UiTheme.animateEnter(header, 0)
        root.addView(header)

        val focusTeam = selectedTeam ?: "CSK"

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
                    .filter { it.optString("iplTeam") == tCode && it.optString("category", "CURRENT") == "CURRENT" }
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
                    UiTheme.attachHoverAndPress(this, hoverGlowColor = meta.primaryColor, normalStrokeColor = if (isSel) meta.primaryColor else UiTheme.BORDER_SUBTLE)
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
            root.addView(buildPlayerListCard(p, showIplPrice = true, animDelay = minOf(idx * 20L, 220L), showRating = true))
        }
    }

    // ==================== PLAYER DATABASE (SEARCHABLE & FILTERABLE) ====================

    private fun showPlayerDatabase() {
        val (root, _) = newStage("DB")
        root.addView(actionButton("← Back to Home", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) {
            showHome()
        })

        val header = card(UiTheme.BG_CARD, UiTheme.CYAN, 16)
        header.addView(label("PLAYER DATABASE & LEGENDS", 20f, UiTheme.TEXT_PRIMARY, bold = true))
        header.addView(label("Tap any player card for complete IPL + International career stats & rating tier.", 12.5f, UiTheme.TEXT_MUTED).apply {
            setPadding(0, dp(4), 0, dp(10))
        })

        val searchBox = field("Search player name, team (CSK, RCB...) or country...")
        header.addView(searchBox)

        var activeFilter = "ALL"
        var activeSet = "ALL"
        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        val setScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val setRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        setScroll.addView(setRow)
        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun refreshList() {
            listContainer.removeAllViews()
            val q = searchBox.text.toString().trim().lowercase(Locale.US)
            val matched = mutableListOf<JSONObject>()
            for (i in 0 until engine.players.length()) {
                val p = engine.players.getJSONObject(i)
                when (activeFilter) {
                    "LEGENDS" -> if (!p.optBoolean("legend", false)) continue
                    "ALL" -> {}
                    else -> if (p.optString("role") != activeFilter) continue
                }
                if (activeSet != "ALL" && p.optString("set") != activeSet) continue
                if (q.isNotEmpty()) {
                    val hay = "${p.optString("name")} ${p.optString("iplTeam")} ${p.optString("country")} ${p.optString("style")} ${p.optString("setName")}".lowercase(Locale.US)
                    if (!hay.contains(q)) continue
                }
                matched.add(p)
            }
            listContainer.addView(label("Showing ${matched.size} players (sorted by Rating)", 12f, UiTheme.TEXT_MUTED).apply {
                setPadding(dp(4), 0, 0, dp(8))
            })
            matched.take(90).forEachIndexed { idx, p ->
                listContainer.addView(buildPlayerListCard(p, showIplPrice = true, animDelay = minOf(idx * 12L, 160L), showRating = true))
            }
            if (matched.size > 90) {
                listContainer.addView(label("Refine search to view remaining ${matched.size - 90} players.", 12.5f, UiTheme.GOLD_LIGHT, center = true).apply {
                    setPadding(0, dp(10), 0, dp(10))
                })
            }
        }

        val setChips = mutableMapOf<String, TextView>()
        val setOptions = listOf("ALL") + Engine.SET_ORDER
        setOptions.forEachIndexed { idx, sc ->
            val title = if (sc == "ALL") "ALL SETS" else sc
            val sChip = pill(title, if (sc == activeSet) UiTheme.GOLD else UiTheme.BG_SURFACE, if (sc == activeSet) Color.BLACK else UiTheme.TEXT_MUTED).apply {
                textSize = 10.5f
                setPadding(dp(10), dp(6), dp(10), dp(6))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (idx < setOptions.size - 1) rightMargin = dp(6)
                }
                UiTheme.attachHoverAndPress(this, hoverGlowColor = UiTheme.GOLD)
                setOnClickListener {
                    activeSet = sc
                    setChips.forEach { (k, v) ->
                        val sel = k == activeSet
                        v.background = UiTheme.roundedCard(if (sel) UiTheme.GOLD else UiTheme.BG_SURFACE, UiTheme.BORDER_SUBTLE, 1, 16, this@MainActivity)
                        v.setTextColor(if (sel) Color.BLACK else UiTheme.TEXT_MUTED)
                    }
                    refreshList()
                }
            }
            setChips[sc] = sChip
            setRow.addView(sChip)
        }

        val chips = mutableMapOf<String, TextView>()
        val filters = listOf("ALL", "BAT", "BOWL", "AR", "WK", "LEGENDS")
        filters.forEachIndexed { idx, f ->
            val chip = pill(
                if (f == "LEGENDS") "LEG" else f,
                if (f == activeFilter) UiTheme.CYAN else UiTheme.BG_SURFACE,
                if (f == activeFilter) Color.BLACK else UiTheme.TEXT_SECONDARY
            ).apply {
                gravity = Gravity.CENTER
                textSize = 10.5f
                setPadding(dp(4), dp(8), dp(4), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx < filters.size - 1) rightMargin = dp(4)
                }
                UiTheme.attachHoverAndPress(this)
                setOnClickListener {
                    activeFilter = f
                    chips.forEach { (k, v) ->
                        val sel = k == activeFilter
                        val col = if (k == "LEGENDS") UiTheme.GOLD else UiTheme.CYAN
                        v.background = UiTheme.roundedCard(if (sel) col else UiTheme.BG_SURFACE, UiTheme.BORDER_SUBTLE, 1, 18, this@MainActivity)
                        v.setTextColor(if (sel) Color.BLACK else UiTheme.TEXT_SECONDARY)
                    }
                    refreshList()
                }
            }
            chips[f] = chip
            filterRow.addView(chip)
        }
        header.addView(filterRow)
        header.addView(setScroll)
        root.addView(header)
        root.addView(listContainer)

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { refreshList() }
        })
        refreshList()
    }

    private fun buildPlayerListCard(
        p: JSONObject,
        showIplPrice: Boolean,
        animDelay: Long = 0L,
        showRating: Boolean = isRatingVisible()
    ): View {
        val rating = p.optInt("rating", 75)
        val iplTeam = p.optString("iplTeam", "CSK")
        val meta = engine.teamMeta[iplTeam]
        val (tierCol, _) = UiTheme.tierColors(rating)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = UiTheme.glassCard(UiTheme.BG_CARD, UiTheme.BORDER_SUBTLE, 1, 14, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) }
            UiTheme.attachHoverAndPress(this)
            setOnClickListener { showPlayerDetail(p, showRating) }
        }

        val avatar = avatarFor(p, shimmer = false, showRating = showRating).apply {
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(82)).apply { rightMargin = dp(12) }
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
        if (showRating) {
            titleRow.addView(pill("★ $rating", 0x33FFB800, tierCol))
        } else {
            titleRow.addView(pill(p.optString("role"), UiTheme.BG_SURFACE, UiTheme.CYAN))
        }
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
                    .apply { rightMargin = dp(6) }
            })
        }
        val setCode = p.optString("set", "")
        if (setCode.isNotEmpty()) {
            metaRow.addView(pill(setCode, UiTheme.BG_SURFACE, UiTheme.CYAN).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { rightMargin = dp(6) }
            })
        }
        if (showRating && p.optString("category") == "LEGEND") {
            metaRow.addView(pill("LEGEND", 0x44FFB800, UiTheme.GOLD_LIGHT).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { rightMargin = dp(6) }
            })
        }
        val priceText = if (showIplPrice && p.optInt("price", 0) > 0) {
            "${money(p.optInt("price"))} • Base ${money(p.optInt("base"))}"
        } else {
            "Base ${money(p.optInt("base"))}"
        }
        metaRow.addView(label(priceText, 11.5f, UiTheme.EMERALD, bold = true))
        info.addView(metaRow)

        row.addView(info)
        if (animDelay > 0) UiTheme.animateEnter(row, animDelay, 12)
        return row
    }

    // ==================== COMPLETE IPL + INTERNATIONAL STATS DIALOG ====================

    private fun showPlayerDetail(p: JSONObject, showRating: Boolean = isRatingVisible()) {
        val rating = p.optInt("rating", 75)
        val iplTeam = p.optString("iplTeam", "CSK")
        val meta = engine.teamMeta[iplTeam]
        val (tierCol, tierLight) = UiTheme.tierColors(rating)

        val outerScroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(UiTheme.BG_SURFACE)
        }
        outerScroll.addView(container)

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        top.addView(
            avatarFor(p, shimmer = true, showRating = showRating).apply {
                layoutParams = LinearLayout.LayoutParams(dp(96), dp(124)).apply { rightMargin = dp(14) }
            }
        )
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        right.addView(label(p.optString("name"), 20f, UiTheme.TEXT_PRIMARY, bold = true))
        right.addView(label(p.optString("style", p.optString("role")), 12.5f, UiTheme.TEXT_SECONDARY).apply {
            setPadding(0, dp(3), 0, dp(6))
        })
        right.addView(label("Country: ${p.optString("country")} • Jersey #${p.optInt("jersey", 7)}", 12f, UiTheme.TEXT_MUTED))
        right.addView(label("Franchise: ${meta?.fullName ?: iplTeam}", 12f, UiTheme.CYAN, bold = true).apply {
            setPadding(0, dp(2), 0, dp(6))
        })
        if (showRating) {
            val tierLabel = when {
                p.optString("category") == "LEGEND" -> "ALL-TIME LEGEND ($rating OVR)"
                rating >= 92 -> "ICONIC ($rating OVR)"
                rating >= 85 -> "MARQUEE ($rating OVR)"
                rating >= 78 -> "PRO ($rating OVR)"
                else -> "EMERGING ($rating OVR)"
            }
            right.addView(pill(tierLabel, 0x33FFB800, tierLight).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            })
        } else {
            right.addView(pill("RATING LOCKED UNTIL FINALS", 0x3329B6F6, UiTheme.CYAN).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            })
        }
        top.addView(right)
        container.addView(top)

        val purseBox = card(UiTheme.BG_CARD, if (showRating) tierCol else (meta?.primaryColor ?: UiTheme.CYAN), 12)
        purseBox.addView(
            label(
                "Auction Base: ${money(p.optInt("base"))}   •   2026 Value: ${money(p.optInt("price", p.optInt("base")))}",
                13f,
                UiTheme.EMERALD,
                bold = true,
                center = true
            )
        )
        container.addView(purseBox)

        container.addView(buildStatsSection("IPL CAREER STATS", UiTheme.GOLD, p.optJSONObject("ipl"), "No IPL appearances yet"))
        container.addView(buildStatsSection("INTERNATIONAL CAREER (ALL FORMATS)", UiTheme.CYAN, p.optJSONObject("intl"), "Uncapped in International cricket"))

        AlertDialog.Builder(this)
            .setView(outerScroll)
            .setPositiveButton("Close", null)
            .show()
    }

    private fun buildStatsSection(title: String, accent: Int, statsObj: JSONObject?, emptyMsg: String): View {
        val box = card(UiTheme.BG_CARD, accent, 14)
        box.addView(label(title, 11.5f, accent, bold = true).apply { setPadding(0, 0, 0, dp(8)) })
        if (statsObj == null || statsObj.optInt("m", 0) == 0) {
            box.addView(label(emptyMsg, 12.5f, UiTheme.TEXT_MUTED, center = true))
            return box
        }

        val items = listOf(
            "MATCHES" to statsObj.optInt("m", 0).toString(),
            "RUNS" to statsObj.optInt("r", 0).toString(),
            "BAT AVG" to "%.1f".format(Locale.US, statsObj.optDouble("avg", 0.0)),
            "STRIKE RATE" to "%.1f".format(Locale.US, statsObj.optDouble("sr", 0.0)),
            "HIGH SCORE" to statsObj.optString("hs", "-"),
            "100s / 50s" to statsObj.optString("f50", "0/0"),
            "WICKETS" to statsObj.optInt("w", 0).toString(),
            "ECONOMY" to if (statsObj.optInt("w", 0) > 0) "%.1f".format(Locale.US, statsObj.optDouble("econ", 0.0)) else "-",
            "BEST BOWL" to statsObj.optString("best", "-")
        )
        items.chunked(3).forEachIndexed { rIdx, rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (rIdx < 2) bottomMargin = dp(6)
                }
            }
            rowItems.forEachIndexed { idx, (k, v) ->
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                    background = UiTheme.roundedCard(UiTheme.BG_SURFACE, UiTheme.BORDER_SUBTLE, 1, 10, this@MainActivity)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx < 2) rightMargin = dp(6)
                    }
                }
                cell.addView(label(v, 14.5f, UiTheme.TEXT_PRIMARY, bold = true, center = true))
                cell.addView(label(k, 9.5f, UiTheme.TEXT_MUTED, bold = true, center = true))
                row.addView(cell)
            }
            box.addView(row)
        }
        return box
    }

    // ==================== AUCTION SETUP & CONNECTION ====================

    private fun showSetup(create: Boolean, soloPreset: Boolean = false) {
        val (root, _) = newStage(if (create) "SETUP_CREATE" else "SETUP_JOIN")
        root.addView(actionButton("← Back", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) {
            showHome()
        })

        val form = card(UiTheme.BG_CARD, if (soloPreset) UiTheme.GOLD else if (create) UiTheme.EMERALD else UiTheme.CYAN, 18)
        val titleText = when {
            soloPreset -> "SOLO VS AI FRANCHISES"
            create -> "HOST AUCTION ROOM"
            else -> "JOIN AUCTION ROOM"
        }
        form.addView(label(titleText, 21f, UiTheme.TEXT_PRIMARY, bold = true))
        form.addView(
            label(
                if (create) "Configure auction mode & rules. Ratings stay hidden until final verdict!"
                else "Pair with Host in Bluetooth settings first, then enter the 4-digit code shown on Host.",
                12.5f,
                UiTheme.TEXT_MUTED
            ).apply { setPadding(0, dp(4), 0, dp(12)) }
        )

        form.addView(label("Your Manager Name", 12f, UiTheme.TEXT_SECONDARY, bold = true))
        val nameInput = field("Enter your name", prefs.getString("name", "") ?: "")
        form.addView(nameInput)

        var teamSpin: Spinner? = null
        if (create) {
            form.addView(label("Select Franchise", 12f, UiTheme.TEXT_SECONDARY, bold = true))
            val teamLabels = engine.teams.map { t ->
                val m = engine.teamMeta[t]!!
                "$t — ${m.fullName} (2026 Purse: ${money(m.preAuctionPurseLakhs)})"
            }
            teamSpin = spinner(teamLabels, engine.teams.indexOf(team).coerceAtLeast(0))
            form.addView(teamSpin)
        } else {
            form.addView(
                label(
                    "Franchise Picker: Once connected to Host, only unpicked franchises will be shown (teams already claimed by Host or other friends are hidden).",
                    11.5f,
                    UiTheme.CYAN
                ).apply { setPadding(dp(2), dp(2), dp(2), dp(10)) }
            )
        }

        form.addView(label("4-Digit Room Code", 12f, UiTheme.TEXT_SECONDARY, bold = true))
        val codeInput = field(
            if (create) "4-digit room code" else "Enter 4-digit code shown on Host",
            if (create) (1000..9999).random().toString() else ""
        ).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        form.addView(codeInput)

        var modeSpin: Spinner? = null
        var budgetInput: EditText? = null
        var secondsInput: EditText? = null
        var aiSpin: Spinner? = null
        var customSquadSpin: Spinner? = null
        var customOvsSpin: Spinner? = null
        var customRtmCheck: CheckBox? = null
        var customBox: LinearLayout? = null

        if (create) {
            form.addView(label("Auction Format & Rules", 12f, UiTheme.TEXT_SECONDARY, bold = true))
            modeSpin = spinner(Engine.ALL_MODES, 0)
            form.addView(modeSpin)

            val ruleSummary = label("", 12f, UiTheme.GOLD_LIGHT).apply {
                setPadding(dp(4), 0, dp(4), dp(10))
            }
            form.addView(ruleSummary)

            form.addView(label("Starting Purse in Crore", 12f, UiTheme.TEXT_SECONDARY, bold = true))
            budgetInput = field("Purse in crore", "125")
            form.addView(budgetInput)

            form.addView(label("Bid Countdown (seconds)", 12f, UiTheme.TEXT_SECONDARY, bold = true))
            secondsInput = field("Seconds (5–120)", "15")
            form.addView(secondsInput)

            form.addView(label("AI Rival Franchises", 12f, UiTheme.TEXT_SECONDARY, bold = true))
            aiSpin = spinner(
                listOf("0 AI (Bluetooth Friends Only)", "3 AI Rivals (4 Teams)", "5 AI Rivals (6 Teams)", "9 AI Rivals (Full 10 Teams)"),
                if (soloPreset) 3 else 0
            )
            form.addView(aiSpin)

            customBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            customBox.addView(label("Custom Max Squad Size", 12f, UiTheme.TEXT_SECONDARY, bold = true))
            customSquadSpin = spinner(listOf("25 Players", "11 Players"), 0)
            customBox.addView(customSquadSpin)

            customBox.addView(label("Custom Max Overseas Limit", 12f, UiTheme.TEXT_SECONDARY, bold = true))
            customOvsSpin = spinner(listOf("8 Overseas", "4 Overseas"), 0)
            customBox.addView(customOvsSpin)

            customRtmCheck = CheckBox(this).apply {
                text = "Enable RTM (3 Cards per Team)"
                setTextColor(UiTheme.TEXT_PRIMARY)
                setPadding(dp(4), dp(6), dp(4), dp(10))
            }
            customBox.addView(customRtmCheck)
            form.addView(customBox)

            customSquadSpin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (position == 1) {
                        customOvsSpin.setSelection(1) // 11-player match supports max 4 overseas
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }

            modeSpin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val m = Engine.ALL_MODES[position]
                    customBox.visibility = if (m == Engine.MODE_CUSTOM) View.VISIBLE else View.GONE
                    when (m) {
                        Engine.MODE_MEGA_RTM -> {
                            budgetInput.setText("125")
                            budgetInput.isEnabled = true
                            ruleSummary.text = "Sets M1→UC1 (Random Draw) • Max 25 • 8 OVS • 3 RTM • ${Engine.roleBoundsFor(25).summaryText()}"
                        }
                        Engine.MODE_MEGA_NO_RTM -> {
                            budgetInput.setText("125")
                            budgetInput.isEnabled = true
                            ruleSummary.text = "Sets M1→UC1 (Random Draw) • Max 25 • 8 OVS • No RTM • ${Engine.roleBoundsFor(25).summaryText()}"
                        }
                        Engine.MODE_MINI -> {
                            budgetInput.setText("64")
                            budgetInput.isEnabled = false
                            ruleSummary.text = "Sets M1→UC1 (Random Draw) • IPL 2026 Purses • Max 25 • 8 OVS • ${Engine.roleBoundsFor(25).summaryText()}"
                        }
                        Engine.MODE_CLASSIC_11 -> {
                            budgetInput.setText("100")
                            budgetInput.isEnabled = true
                            ruleSummary.text = "Sets M1→SP1 (Random Draw) • Max 11 • 4 OVS • ${Engine.roleBoundsFor(11).summaryText()}"
                        }
                        Engine.MODE_LEGENDS_11 -> {
                            budgetInput.setText("100")
                            budgetInput.isEnabled = true
                            ruleSummary.text = "Legends Sets (Random Draw) • Max 11 • 4 OVS • ${Engine.roleBoundsFor(11).summaryText()}"
                        }
                        else -> {
                            budgetInput.isEnabled = true
                            ruleSummary.text = "Custom: 25-squad (${Engine.roleBoundsFor(25).summaryText()}) or 11-squad (${Engine.roleBoundsFor(11).summaryText()})."
                        }
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }

        form.addView(space(6))
        form.addView(
            actionButton(
                if (soloPreset) "Launch Solo AI Lobby" else if (create) "Open Auction Room" else "Choose Paired Host Phone",
                if (soloPreset) UiTheme.GOLD else if (create) UiTheme.EMERALD else UiTheme.CYAN,
                Color.BLACK
            ) {
                name = nameInput.text.toString().trim()
                code = codeInput.text.toString().trim()
                if (name.isEmpty() || code.length != 4) {
                    toast("Enter your name and a 4-digit room code")
                    return@actionButton
                }
                prefs.edit().putString("name", name).apply()
                if (create) {
                    team = engine.teams[teamSpin!!.selectedItemPosition]
                    val b = budgetInput?.text.toString().toIntOrNull()
                    val s = secondsInput?.text.toString().toIntOrNull()
                    if (b == null || b !in 1..1000 || s == null || s !in 5..120) {
                        toast("Enter valid purse (1–1000 Cr) and timer (5–120s)")
                        return@actionButton
                    }
                    val chosenMode = modeSpin!!.selectedItem.toString()
                    val cSquad = if (customSquadSpin?.selectedItemPosition == 1) 11 else 25
                    val cOvs = if (customOvsSpin?.selectedItemPosition == 1) 4 else 8
                    val cRtm = customRtmCheck?.isChecked == true

                    engine.reset(b * 100, s, chosenMode, code, cSquad, cOvs, cRtm)
                    engine.join(myId, name, team)
                    val aiCounts = listOf(0, 3, 5, 9)
                    val aiToAdd = aiCounts[aiSpin?.selectedItemPosition ?: 0]
                    if (aiToAdd > 0) engine.addAiTeams(aiToAdd)
                    host = true
                    active = true
                    lastLivePlayerIdx = -1
                    if (!soloPreset || aiToAdd == 0) {
                        startTransport()
                        transport?.host()
                    } else {
                        status = "Solo AI Room Ready"
                    }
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
                availableJoinTeams = null
                joinedRoomMode = ""
                team = ""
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
                        liveStatusView?.apply {
                            text = s
                            val err = s.contains("failed", true) || s.contains("Wrong", true) || s.contains("disconnected", true)
                            setTextColor(if (err) UiTheme.CRIMSON else UiTheme.TEXT_MUTED)
                        }
                        lobbyPeerBadge?.text = "${transport?.connectedCount() ?: 0} BT FRIENDS"
                        if (liveStatusView == null && currentScreenTag == "WAITING") renderWaitingForHost()
                    }
                }
            }
        )
    }

    private fun connect() {
        startTransport()
        val d = remote ?: return
        val alreadyJoined = engine.state.has("members") && engine.members().has(myId) && team.isNotEmpty()
        val hello = if (alreadyJoined) {
            JSONObject()
                .put("type", "join")
                .put("id", myId)
                .put("name", name)
                .put("team", team)
                .put("code", code)
        } else {
            availableJoinTeams = null
            JSONObject()
                .put("type", "probe")
                .put("id", myId)
                .put("name", name)
                .put("code", code)
        }
        transport?.connect(d, hello.toString())
    }

    private fun buildTeamsPayload(): String {
        return JSONObject()
            .put("type", "teams")
            .put("available", JSONArray(engine.availableTeams()))
            .put("mode", engine.state.optString("mode"))
            .put("maxSquad", engine.maxSquad())
            .toString()
    }

    private fun receive(peer: Transport.Peer, msg: JSONObject) {
        val type = msg.optString("type")
        if (host) {
            if (type == "probe") {
                if (msg.optString("code") != engine.state.optString("code")) {
                    sendError(peer, "Wrong room code (Host is ${engine.state.optString("code")})")
                    return
                }
                val who = msg.optString("id")
                if (who.isNotEmpty() && engine.members().has(who)) {
                    if (transport?.peers?.any { it !== peer && it.id == who } == true) {
                        sendError(peer, "Identity already connected")
                        return
                    }
                    peer.id = who
                    publish()
                    return
                }
                if (engine.state.optString("phase") != "LOBBY") {
                    sendError(peer, "Auction already started")
                    return
                }
                peer.send(buildTeamsPayload())
            } else if (type == "join") {
                if (msg.optString("code") != engine.state.optString("code")) {
                    sendError(peer, "Wrong room code (Host is ${engine.state.optString("code")})")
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
                    if (err == "Team unavailable" && engine.state.optString("phase") == "LOBBY") {
                        peer.send(buildTeamsPayload())
                    }
                    return
                }
                peer.id = who
                status = "Peer joined (${transport?.connectedCount() ?: 0} BT connected)"
                publish()
            } else if (peer.id.isNotEmpty()) {
                when (type) {
                    "bid" -> {
                        val err = engine.bid(peer.id, msg.getInt("price"), msg.getInt("index"), msg.optInt("targetPrice", 0))
                        if (err != null) sendError(peer, err) else publish()
                    }
                    "pass" -> {
                        engine.pass(peer.id)
                        publish()
                    }
                    "rtm" -> {
                        val err = engine.rtmRespond(peer.id, msg.optBoolean("accept"), msg.optInt("raisePrice", 0))
                        if (err != null) sendError(peer, err) else publish()
                    }
                }
            }
        } else {
            when (type) {
                "teams" -> {
                    val arr = msg.optJSONArray("available") ?: JSONArray()
                    val avail = (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() }
                    availableJoinTeams = avail
                    joinedRoomMode = msg.optString("mode", "")
                    joinedRoomSquadSize = msg.optInt("maxSquad", 25)
                    if (team !in avail) team = avail.firstOrNull() ?: ""
                    status = if (avail.isEmpty()) "All 10 franchises are already taken" else "Connected! Pick an available franchise below."
                    if (!engine.state.has("members")) renderWaitingForHost()
                }
                "state" -> {
                    availableJoinTeams = null
                    engine.state = msg.getJSONObject("state")
                    render()
                }
                "error" -> {
                    val errMsg = msg.optString("message")
                    status = errMsg
                    liveStatusView?.apply {
                        text = errMsg
                        setTextColor(UiTheme.CRIMSON)
                    }
                    toast(errMsg)
                }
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
        if (host && engine.state.optString("phase") == "LOBBY") {
            val payload = buildTeamsPayload()
            transport?.peers?.filter { it.id.isEmpty() }?.forEach { it.send(payload) }
        }
        render()
    }

    private fun sendCommand(type: String, targetPrice: Int = 0) {
        val s = engine.state
        if (host) {
            if (type == "bid") {
                val err = engine.bid(myId, s.getInt("price"), s.getInt("index"), targetPrice)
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
                    .put("targetPrice", targetPrice)
                    .toString()
            )
        }
    }

    private fun sendRtm(acceptOrUse: Boolean, raisedPrice: Int = 0) {
        if (host) {
            val err = engine.rtmRespond(myId, acceptOrUse, raisedPrice)
            if (err != null) toast(err) else publish()
        } else {
            transport?.peers?.firstOrNull()?.send(
                JSONObject()
                    .put("type", "rtm")
                    .put("accept", acceptOrUse)
                    .put("raisePrice", raisedPrice)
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
            "SET_INTRO" -> {
                val sc = engine.currentSetCode()
                if (currentScreenTag == "AUCTION_SET_$sc" && liveRing != null) {
                    liveRing?.update(s.optInt("left", 0), 4, s.optBoolean("paused"))
                } else {
                    renderSetIntro()
                }
            }
            "LIVE" -> {
                if (currentScreenTag == "AUCTION_LIVE" && lastLivePlayerIdx == idx && liveRing != null) {
                    updateLiveStageInPlace()
                } else {
                    renderLiveStage()
                }
            }
            "RTM_ASK", "RTM_COUNTER", "RTM_FINAL" -> {
                val rtmTag = "AUCTION_$phase"
                if (currentScreenTag == rtmTag && lastLivePlayerIdx == idx && liveRing != null) {
                    liveRing?.update(s.optInt("left", 0), 10, s.optBoolean("paused"))
                } else {
                    renderRtmStage(phase)
                }
            }
            "RESULT" -> renderSaleResult()
            "DONE" -> renderWinnerLeaderboard()
            else -> renderLobby()
        }
    }

    private fun renderWaitingForHost() {
        val (root, _) = newStage("WAITING")
        val avail = availableJoinTeams
        if (avail != null) {
            val pickBox = card(UiTheme.BG_CARD, UiTheme.EMERALD, 18)
            pickBox.addView(label("PICK AVAILABLE FRANCHISE", 20f, UiTheme.TEXT_PRIMARY, bold = true, center = true))
            val infoLine = if (joinedRoomMode.isNotEmpty()) {
                "Room $code • $joinedRoomMode\n${Engine.roleBoundsFor(joinedRoomSquadSize).summaryText()}"
            } else {
                "Room $code • Already-taken franchises are hidden"
            }
            pickBox.addView(label(infoLine, 12.5f, UiTheme.GOLD_LIGHT, bold = true, center = true).apply {
                setPadding(0, dp(6), 0, dp(8))
            })
            val takenCount = engine.teams.size - avail.size
            pickBox.addView(
                label(
                    "${avail.size} Available ($takenCount Already Claimed) • Tap a team to join",
                    12f,
                    UiTheme.CYAN,
                    center = true
                ).apply { setPadding(0, 0, 0, dp(10)) }
            )
            val isErr = status.contains("Wrong", true) || status.contains("unavailable", true) ||
                status.contains("failed", true) || status.contains("taken", true) || status.contains("disconnected", true)
            pickBox.addView(
                label(status, 12f, if (isErr) UiTheme.CRIMSON else UiTheme.TEXT_SECONDARY, bold = isErr, center = true)
                    .apply { setPadding(0, 0, 0, dp(10)) }
                    .also { liveStatusView = it }
            )
            if (avail.isEmpty()) {
                pickBox.addView(label("All 10 franchises are taken in this room.", 14f, UiTheme.CRIMSON, bold = true, center = true).apply {
                    setPadding(0, dp(8), 0, dp(14))
                })
            } else {
                avail.forEach { tCode ->
                    val meta = engine.teamMeta[tCode]!!
                    val fg = if (tCode == "CSK") Color.BLACK else Color.WHITE
                    val purseLabel = if (joinedRoomMode == Engine.MODE_MINI) {
                        " • Purse ${money(meta.preAuctionPurseLakhs)}"
                    } else ""
                    pickBox.addView(actionButton("$tCode — ${meta.fullName}$purseLabel", meta.primaryColor, fg) {
                        team = tCode
                        status = "Joining Room $code as $tCode..."
                        liveStatusView?.text = status
                        transport?.peers?.firstOrNull()?.send(
                            JSONObject()
                                .put("type", "join")
                                .put("id", myId)
                                .put("name", name)
                                .put("team", tCode)
                                .put("code", code)
                                .toString()
                        )
                    })
                }
            }
            pickBox.addView(space(4))
            pickBox.addView(actionButton("Edit Room Code", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) {
                showEditJoinDialog()
            })
            pickBox.addView(actionButton("Cancel & Exit", UiTheme.BG_SURFACE, UiTheme.CRIMSON, UiTheme.CRIMSON) { showHome() })
            root.addView(pickBox)
            return
        }

        val box = card(UiTheme.BG_CARD, UiTheme.CYAN, 18)
        box.addView(label("CONNECTING TO HOST", 20f, UiTheme.TEXT_PRIMARY, bold = true, center = true))
        val subLine = if (team.isNotEmpty()) "Target Room: $code  •  Team: $team" else "Target Room: $code  •  Checking available franchises..."
        box.addView(label(subLine, 13.5f, UiTheme.GOLD_LIGHT, bold = true, center = true).apply {
            setPadding(0, dp(6), 0, dp(6))
        })
        val isErr = status.contains("Wrong", true) || status.contains("unavailable", true) ||
            status.contains("failed", true) || status.contains("already", true) || status.contains("disconnected", true)
        box.addView(
            label(
                status.ifEmpty { "Opening Bluetooth link..." },
                13.5f,
                if (isErr) UiTheme.CRIMSON else UiTheme.TEXT_SECONDARY,
                bold = isErr,
                center = true
            ).apply {
                setPadding(0, 0, 0, dp(14))
            }.also { liveStatusView = it }
        )
        box.addView(actionButton("Edit Room Code & Reconnect", UiTheme.GOLD, Color.BLACK) {
            showEditJoinDialog()
        })
        box.addView(actionButton("Retry Bluetooth Connection", UiTheme.CYAN, Color.BLACK) { connect() })
        box.addView(actionButton("Open Bluetooth Settings", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) {
            startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
        })
        box.addView(actionButton("Cancel & Exit", UiTheme.BG_SURFACE, UiTheme.CRIMSON, UiTheme.CRIMSON) { showHome() })
        root.addView(box)
    }

    private fun showEditJoinDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setBackgroundColor(UiTheme.BG_SURFACE)
        }
        box.addView(label("UPDATE ROOM CODE", 17f, UiTheme.GOLD, bold = true))
        box.addView(space(8))
        box.addView(label("4-Digit Room Code (from Host's screen)", 12f, UiTheme.TEXT_SECONDARY, bold = true))
        val cInput = field("Enter 4-digit code", code).apply { inputType = InputType.TYPE_CLASS_NUMBER }
        box.addView(cInput)

        AlertDialog.Builder(this)
            .setView(box)
            .setPositiveButton("Connect & Load Available Teams") { _, _ ->
                val newCode = cInput.text.toString().trim()
                if (newCode.length != 4) {
                    toast("Enter a valid 4-digit code")
                    return@setPositiveButton
                }
                code = newCode
                team = ""
                availableJoinTeams = null
                status = "Connecting to Room $code..."
                connect()
                renderWaitingForHost()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startPhotoPreload() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(18))
            setBackgroundColor(UiTheme.BG_SURFACE)
        }
        val title = label("DOWNLOADING REAL PLAYER PHOTOS", 16f, UiTheme.GOLD, bold = true)
        val progressTxt = label("Connecting to Wikipedia Commons (0/${engine.players.length()})...", 13f, UiTheme.TEXT_SECONDARY).apply {
            setPadding(0, dp(8), 0, dp(8))
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = engine.players.length()
            progress = 0
        }
        box.addView(title)
        box.addView(progressTxt)
        box.addView(bar)

        val dlg = AlertDialog.Builder(this)
            .setView(box)
            .setNegativeButton("Hide (Continues in Background)", null)
            .show()

        PhotoCache.preloadAll(
            this,
            engine.players,
            onProgress = { done, total, hits ->
                bar.progress = done
                progressTxt.text = "Checked $done/$total players • $hits real photos cached offline"
            },
            onComplete = { hits ->
                if (dlg.isShowing) dlg.dismiss()
                toast("Cached $hits real player photos for offline use!")
                if (currentScreenTag == "HOME") showHome()
            }
        )
    }

    private fun renderSetIntro() {
        val s = engine.state
        val sc = engine.currentSetCode()
        val setTitle = engine.currentSetTitle()
        val setCount = engine.countInSet(sc)

        val (root, celebration) = newStage("AUCTION_SET_$sc", withCelebration = true)
        celebration?.burst(intArrayOf(UiTheme.GOLD, UiTheme.CYAN, UiTheme.EMERALD, Color.WHITE))

        val banner = card(UiTheme.BG_CARD, UiTheme.GOLD, 22).apply {
            background = UiTheme.gradientCard(
                intArrayOf(0xFF1F2A4A.toInt(), 0xFF0E1629.toInt()),
                UiTheme.GOLD, 2, 22, this@MainActivity
            )
            setPadding(dp(20), dp(28), dp(20), dp(28))
            gravity = Gravity.CENTER_HORIZONTAL
        }

        banner.addView(pill("OFFICIAL AUCTION SET • $sc", 0x44FFB800, UiTheme.GOLD_LIGHT))
        banner.addView(space(14))
        banner.addView(label(setTitle.uppercase(Locale.US), 26f, UiTheme.TEXT_PRIMARY, bold = true, center = true))
        banner.addView(label("$setCount Players • Randomized Draw Order", 14f, UiTheme.CYAN, bold = true, center = true).apply {
            setPadding(0, dp(6), 0, dp(16))
        })
        val skippedIntro = s.optInt("autoSkippedOvs", 0)
        if (skippedIntro > 0) {
            banner.addView(pill("SKIPPED $skippedIntro OVERSEAS (ALL OVS SLOTS FULL)", 0x3329B6F6, UiTheme.CYAN).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(12)
                }
            })
        }

        val ring = CountdownRingView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84))
            update(s.optInt("left", 4), 4, s.optBoolean("paused"))
        }.also { liveRing = it }
        banner.addView(ring)

        if (host) {
            banner.addView(space(16))
            banner.addView(actionButton("Draw First Player Now", UiTheme.EMERALD, Color.BLACK) {
                engine.beginLiveFromSetIntro()
                publish()
            })
        }
        banner.addView(actionButton("Upcoming Players in Sets (Random Order)", UiTheme.BG_CARD_ALT, UiTheme.GOLD_LIGHT, UiTheme.GOLD) {
            showUpcomingSetsDialog()
        })

        UiTheme.animateEnter(banner, 0)
        root.addView(banner)

        val standingsBox = card(UiTheme.BG_CARD, UiTheme.BORDER_SUBTLE, 16)
        standingsBox.addView(label("ALL FRANCHISES • TEAM RATINGS (POST-BID)", 11.5f, UiTheme.CYAN, bold = true).apply {
            setPadding(0, 0, 0, dp(8))
        })
        val teamList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        populateTeamCards(teamList)
        standingsBox.addView(teamList)
        UiTheme.animateEnter(standingsBox, 120)
        root.addView(standingsBox)
    }

    private fun renderLobby() {
        val (root, _) = newStage("AUCTION_LOBBY")
        val s = engine.state
        val members = engine.members()

        val header = card(UiTheme.BG_CARD, UiTheme.GOLD, 20)
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(pill("ROOM CODE: ${s.optString("code", code)}", 0x44FFB800, UiTheme.GOLD_LIGHT))
        topRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        if (host) {
            topRow.addView(pill("${transport?.connectedCount() ?: 0} BT FRIENDS", 0x3310E88A, UiTheme.EMERALD).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(6)
                }
            }.also { lobbyPeerBadge = it })
        }
        topRow.addView(pill("${members.length()}/10 TEAMS", 0x3329B6F6, UiTheme.CYAN))
        header.addView(topRow)

        header.addView(label(s.optString("mode"), 21f, UiTheme.TEXT_PRIMARY, bold = true).apply {
            setPadding(0, dp(10), 0, dp(2))
        })
        val rtmText = if (engine.rtmEnabled()) "RTM: 3 Cards/Team" else "No RTM"
        header.addView(
            label(
                "Squad ${engine.maxSquad()} • Max ${engine.maxOverseas()} Overseas • $rtmText • Pool: ${s.optJSONArray("queue")?.length() ?: 0}\nRole Balance: ${engine.roleBounds().summaryText()}",
                12f,
                UiTheme.TEXT_SECONDARY
            )
        )
        header.addView(label(status.ifEmpty { "Share room code ${s.optString("code", code)} with paired friends" }, 12f, UiTheme.TEXT_MUTED).apply {
            setPadding(0, dp(6), 0, 0)
        }.also { liveStatusView = it })
        UiTheme.animateEnter(header, 0)
        root.addView(header)

        if (host) {
            val hostBox = card(UiTheme.BG_CARD_ALT, UiTheme.EMERALD, 18)
            hostBox.addView(actionButton("START AUCTION NOW", UiTheme.EMERALD, Color.BLACK) {
                val err = engine.start()
                if (err != null) toast(err) else publish()
            })
            if (members.length() < 10) {
                hostBox.addView(actionButton("Add AI Rivals (Fill up to 10 Teams)", UiTheme.BG_SURFACE, UiTheme.GOLD_LIGHT, UiTheme.GOLD) {
                    val added = engine.addAiTeams(10 - members.length())
                    if (added > 0) publish() else toast("Room already full")
                })
            }
            hostBox.addView(actionButton("Make Phone Discoverable (120s)", UiTheme.BG_SURFACE, UiTheme.CYAN, UiTheme.CYAN) {
                startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
            })
            root.addView(hostBox)
        } else {
            val waitBox = card(UiTheme.BG_CARD_ALT, UiTheme.CYAN, 16)
            waitBox.addView(label("Connected! Waiting for host to start...", 14.5f, UiTheme.CYAN, bold = true, center = true))
            waitBox.addView(space(8))
            waitBox.addView(actionButton("Reconnect to Host", UiTheme.BG_SURFACE, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) { connect() })
            root.addView(waitBox)
        }

        root.addView(label("JOINED FRANCHISES", 12f, UiTheme.GOLD, bold = true).apply {
            setPadding(dp(4), dp(4), 0, dp(8))
        })
        val teamsHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        populateTeamCards(teamsHost)
        root.addView(teamsHost)

        root.addView(space(6))
        root.addView(actionButton("Upcoming Sets & Players (Random Draw)", UiTheme.BG_CARD_ALT, UiTheme.GOLD_LIGHT, UiTheme.GOLD) {
            showUpcomingSetsDialog()
        })
        root.addView(actionButton("Leave Auction", UiTheme.BG_SURFACE, UiTheme.CRIMSON, UiTheme.CRIMSON) { confirmExit() })
    }

    // ==================== REDESIGNED LIVE AUCTION STAGE (RATINGS HIDDEN) ====================

    private fun renderLiveStage() {
        val s = engine.state
        val idx = s.optInt("index", 0)
        val p = engine.player() ?: return
        lastLivePlayerIdx = idx
        lastLivePrice = s.optInt("price", 0)
        lastLiveLeader = s.optString("leader", "")

        val (root, _) = newStage("AUCTION_LIVE")
        val members = engine.members()
        val me = members.optJSONObject(myId)

        // Broadcast Arena Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = UiTheme.glassCard(UiTheme.BG_CARD, UiTheme.BORDER_SUBTLE, 1, 16, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(10) }
        }
        val topLeft = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val (posSet, totSet) = engine.positionInSet()
        val setHeaderRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        setHeaderRow.addView(
            LiveDotView(this).apply {
                dotColor = if (s.optBoolean("paused")) UiTheme.GOLD else UiTheme.EMERALD
                layoutParams = LinearLayout.LayoutParams(dp(12), dp(12)).apply { rightMargin = dp(6) }
            }.also { liveDot = it }
        )
        setHeaderRow.addView(label("SET ${engine.currentSetCode()} ($posSet/$totSet) • ${engine.currentSetTitle()}", 11.5f, UiTheme.GOLD, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        topLeft.addView(setHeaderRow)
        topLeft.addView(label(formatMySummary(me), 12f, UiTheme.EMERALD, bold = true).also { liveMyPurseView = it })
        topLeft.addView(label(formatMyRoleProgress(me), 10.5f, UiTheme.GOLD_LIGHT, bold = true).also { liveRoleBarView = it })
        topLeft.addView(label(status, 10.5f, UiTheme.TEXT_MUTED).also { liveStatusView = it })
        topBar.addView(topLeft)

        val upcomingChip = pill("SETS ▾", 0x3329B6F6, UiTheme.CYAN).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(8)
            }
            UiTheme.attachHoverAndPress(this, hoverGlowColor = UiTheme.CYAN)
            setOnClickListener { showUpcomingSetsDialog() }
        }
        topBar.addView(upcomingChip)

        val ring = CountdownRingView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(62), dp(62))
            update(s.optInt("left", 15), s.optInt("seconds", 15), s.optBoolean("paused"))
        }.also { liveRing = it }
        topBar.addView(ring)
        root.addView(topBar)

        val autoSkipped = s.optInt("autoSkippedOvs", 0)
        if (autoSkipped > 0) {
            val skipCard = card(0x440D2238, UiTheme.CYAN, 14).apply {
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                }
            }
            skipCard.addView(label("Skipped $autoSkipped Overseas player(s) automatically — all franchises full on Overseas!", 11.5f, UiTheme.CYAN, bold = true, center = true))
            root.addView(skipCard)
        }

        // Spotlight Player Card (Ratings Hidden!)
        val iplTeam = p.optString("iplTeam", "CSK")
        val tMeta = engine.teamMeta[iplTeam]
        val cardBorder = tMeta?.primaryColor ?: UiTheme.CYAN

        val stageCard = card(UiTheme.BG_CARD, cardBorder, 20).apply {
            background = UiTheme.gradientCard(
                intArrayOf(0xFF16223D.toInt(), 0xFF0D1426.toInt()),
                cardBorder, 2, 20, this@MainActivity
            )
            UiTheme.attachHoverAndPress(this, hoverGlowColor = cardBorder, normalStrokeColor = cardBorder)
            setOnClickListener { showPlayerDetail(p, showRating = false) }
        }

        val heroRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heroRow.addView(
            avatarFor(p, shimmer = true, showRating = false).apply {
                layoutParams = LinearLayout.LayoutParams(dp(116), dp(148)).apply { rightMargin = dp(14) }
            }
        )

        val pInfo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        pInfo.addView(label(p.optString("name"), 21.5f, UiTheme.TEXT_PRIMARY, bold = true))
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
        badgeRow.addView(pill(p.optString("country"), UiTheme.BG_SURFACE, UiTheme.TEXT_SECONDARY))
        pInfo.addView(badgeRow)

        pInfo.addView(label("Base: ${money(p.optInt("base"))}  •  2026: ${money(p.optInt("price", p.optInt("base")))}", 11.5f, UiTheme.TEXT_MUTED).apply {
            setPadding(0, dp(7), 0, dp(4))
        })
        if (engine.rtmEnabled() && tMeta != null) {
            pInfo.addView(label("RTM Eligible: $iplTeam", 11f, UiTheme.GOLD_LIGHT, bold = true))
        }
        pInfo.addView(label("Ratings hidden • Tap card for IPL & Intl stats ▸", 11f, UiTheme.CYAN, bold = true))
        heroRow.addView(pInfo)
        stageCard.addView(heroRow)

        // Dual Stats Strip WITHOUT OVR Rating!
        val iplObj = p.optJSONObject("ipl")
        val intlObj = p.optJSONObject("intl")
        val isBowler = p.optString("role") == "BOWL"
        val statItems = if (isBowler) {
            listOf(
                "IPL M" to (iplObj?.optInt("m", 0) ?: 0).toString(),
                "IPL W" to (iplObj?.optInt("w", 0) ?: 0).toString(),
                "IPL ECO" to if ((iplObj?.optInt("w", 0) ?: 0) > 0) "%.1f".format(Locale.US, iplObj?.optDouble("econ", 0.0) ?: 0.0) else "-",
                "INTL M" to (intlObj?.optInt("m", 0) ?: 0).toString(),
                "INTL W" to (intlObj?.optInt("w", 0) ?: 0).toString()
            )
        } else {
            listOf(
                "IPL M" to (iplObj?.optInt("m", 0) ?: 0).toString(),
                "IPL R" to (iplObj?.optInt("r", 0) ?: 0).toString(),
                "IPL SR" to "%.0f".format(Locale.US, iplObj?.optDouble("sr", 0.0) ?: 0.0),
                "INTL M" to (intlObj?.optInt("m", 0) ?: 0).toString(),
                "INTL R" to (intlObj?.optInt("r", 0) ?: 0).toString()
            )
        }
        val miniStats = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(12) }
        }
        statItems.forEachIndexed { idxStat, (k, v) ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(6), dp(4), dp(6))
                background = UiTheme.roundedCard(0x6605070E, UiTheme.BORDER_SUBTLE, 1, 10, this@MainActivity)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idxStat < statItems.size - 1) rightMargin = dp(5)
                }
            }
            cell.addView(label(v, 13.5f, UiTheme.TEXT_PRIMARY, bold = true, center = true))
            cell.addView(label(k, 9.5f, UiTheme.TEXT_MUTED, bold = true, center = true))
            miniStats.addView(cell)
        }
        stageCard.addView(miniStats)
        UiTheme.animateEnter(stageCard, 0)
        root.addView(stageCard)

        // Bidding Console
        val bidBox = card(UiTheme.BG_CARD_ALT, UiTheme.GOLD, 18)
        bidBox.addView(label("CURRENT HAMMER BID", 11f, UiTheme.TEXT_MUTED, bold = true, center = true))
        bidBox.addView(label(money(s.optInt("price")), 34f, UiTheme.GOLD, bold = true, center = true).also {
            livePriceView = it
        })
        bidBox.addView(label("", 14f, UiTheme.TEXT_SECONDARY, bold = true, center = true).apply {
            setPadding(0, dp(2), 0, dp(6))
        }.also { liveLeaderView = it })

        val tickerScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        val tickerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }.also { liveBidTickerRow = it }
        tickerScroll.addView(tickerRow)
        bidBox.addView(tickerScroll)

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

        val jumpRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }.also { liveJumpRow = it }
        bidBox.addView(jumpRow)
        root.addView(bidBox)

        // Side-by-Side Upcoming & Log Utility Bar
        val utilRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(4)
            }
        }
        utilRow.addView(
            actionButton("Upcoming Sets", UiTheme.BG_CARD_ALT, UiTheme.CYAN, UiTheme.CYAN) { showUpcomingSetsDialog() }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) }
            }
        )
        utilRow.addView(
            actionButton("Auction Log", UiTheme.BG_CARD_ALT, UiTheme.GOLD_LIGHT, UiTheme.GOLD) { showAuctionLog() }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        root.addView(utilRow)

        if (host) {
            val hostBar = card(UiTheme.BG_CARD, UiTheme.BORDER_SUBTLE, 16)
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
            hostBar.addView(actionButton("Skip to Next Set", UiTheme.BG_CARD_ALT, UiTheme.CYAN, UiTheme.CYAN) {
                engine.skipToNextSet()
                publish()
            })
            hostBar.addView(actionButton("Finish Auction & Reveal Winner", UiTheme.BG_SURFACE, UiTheme.PURPLE, UiTheme.PURPLE) {
                AlertDialog.Builder(this)
                    .setTitle("Finish Auction & Reveal Ratings?")
                    .setMessage("This will finalize bidding, reveal all player ratings, and crown the Champion Team.")
                    .setPositiveButton("Finish & Reveal Winner") { _, _ ->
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

        root.addView(label("FRANCHISE STANDINGS (TAP TEAM FOR SQUAD)", 11.5f, UiTheme.CYAN, bold = true).apply {
            setPadding(dp(4), dp(4), 0, dp(8))
        })
        val teamsHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { liveTeamsContainer = it }
        root.addView(teamsHost)

        root.addView(space(4))
        root.addView(actionButton("Exit to Home", UiTheme.BG_SURFACE, UiTheme.CRIMSON, UiTheme.CRIMSON) { confirmExit() })

        updateLiveStageInPlace()
    }

    private fun formatMySummary(me: JSONObject?): String {
        if (me == null) return ""
        val sq = me.optJSONArray("squad")
        var ovs = 0
        if (sq != null) {
            for (i in 0 until sq.length()) {
                if (sq.getJSONObject(i).optString("country", "India") != "India") ovs++
            }
        }
        val rtmSuffix = if (engine.rtmEnabled()) " • RTM:${me.optInt("rtmLeft", 0)}" else ""
        return "${me.optString("team")} ${money(me.optInt("purse"))} • ${sq?.length() ?: 0}/${engine.maxSquad()} ($ovs/${engine.maxOverseas()} OVS)$rtmSuffix"
    }

    private fun formatMyRoleProgress(me: JSONObject?): String {
        if (me == null) return ""
        val sq = me.optJSONArray("squad")
        var wk = 0
        var bowl = 0
        var ar = 0
        var bat = 0
        if (sq != null) {
            for (i in 0 until sq.length()) {
                when (sq.getJSONObject(i).optString("role", "BAT")) {
                    "WK" -> wk++
                    "BOWL" -> bowl++
                    "AR" -> ar++
                    else -> bat++
                }
            }
        }
        val b = engine.roleBounds()
        return "Roles: WK $wk/${b.minWk} • BOWL $bowl/${b.minBowl} • AR $ar/${b.minAr} • BAT $bat"
    }

    private fun updateLiveStageInPlace() {
        val s = engine.state
        val price = s.optInt("price", 0)
        val leaderId = s.optString("leader", "")
        val paused = s.optBoolean("paused")
        val members = engine.members()
        val me = members.optJSONObject(myId)

        liveDot?.dotColor = if (paused) UiTheme.GOLD else UiTheme.EMERALD
        liveRing?.update(s.optInt("left", 0), s.optInt("seconds", 15), paused)
        liveStatusView?.text = status
        liveMyPurseView?.text = formatMySummary(me)
        liveRoleBarView?.text = formatMyRoleProgress(me)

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

        liveBidTickerRow?.let { tr ->
            tr.removeAllViews()
            val log = s.optJSONArray("bidLog")
            if (log != null && log.length() > 0) {
                for (i in 0 until log.length()) {
                    val item = log.getJSONObject(i)
                    val tCode = item.optString("team")
                    val tMeta = engine.teamMeta[tCode]
                    val isLast = i == log.length() - 1
                    val chip = pill(
                        "$tCode ${money(item.optInt("price"))}",
                        if (isLast) (tMeta?.primaryColor ?: UiTheme.GOLD) else UiTheme.BG_SURFACE,
                        if (isLast && tCode == "CSK") Color.BLACK else Color.WHITE
                    ).apply {
                        textSize = 10.5f
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            rightMargin = dp(6)
                        }
                    }
                    if (isLast) UiTheme.slideInLeft(chip)
                    tr.addView(chip)
                }
            } else {
                tr.addView(label("Awaiting opening bid...", 11f, UiTheme.TEXT_MUTED))
            }
        }

        liveJumpRow?.let { jr ->
            jr.removeAllViews()
            val canBid = !paused && !iLead && !iPassed
            val jumpOffsets = listOf(50 to "+50L", 100 to "+1Cr", 200 to "+2Cr")
            jumpOffsets.forEachIndexed { idxOff, (amt, lbl) ->
                val target = maxOf(nextPrice, price + amt)
                val jb = Button(this).apply {
                    text = "$lbl (${money(target)})"
                    isAllCaps = false
                    textSize = 11f
                    setTextColor(if (canBid) UiTheme.GOLD_LIGHT else UiTheme.TEXT_MUTED)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    setPadding(dp(6), dp(8), dp(6), dp(8))
                    background = UiTheme.roundedCard(UiTheme.BG_SURFACE, UiTheme.BORDER_SUBTLE, 1, 10, this@MainActivity)
                    isEnabled = canBid
                    alpha = if (canBid) 1f else 0.45f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idxOff < jumpOffsets.size - 1) rightMargin = dp(6)
                    }
                    UiTheme.attachHoverAndPress(this, hoverGlowColor = UiTheme.CYAN)
                    setOnClickListener { sendCommand("bid", target) }
                }
                jr.addView(jb)
            }
        }

        liveTeamsContainer?.let { populateTeamCards(it) }
    }

    // ==================== RTM (RIGHT TO MATCH) STAGE ====================

    private fun renderRtmStage(phase: String) {
        val s = engine.state
        val p = engine.player() ?: return
        lastLivePlayerIdx = s.optInt("index", 0)

        val (root, _) = newStage("AUCTION_$phase")
        val rtmTeamId = s.optString("rtmTeamId")
        val rtmTeamCode = s.optString("rtmTeamCode")
        val winnerId = s.optString("rtmWinnerId")
        val winnerTeam = s.optString("rtmWinnerTeam")
        val rtmPrice = s.optInt("rtmPrice")

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = UiTheme.glassCard(UiTheme.BG_CARD, UiTheme.GOLD, 1, 16, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(12) }
        }
        val tLeft = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        tLeft.addView(pill("RIGHT TO MATCH (RTM) SHOWDOWN", 0x44FFB800, UiTheme.GOLD_LIGHT))
        tLeft.addView(label(p.optString("name"), 20f, UiTheme.TEXT_PRIMARY, bold = true).apply {
            setPadding(0, dp(6), 0, dp(2))
        })
        tLeft.addView(label("Highest Bid: $winnerTeam @ ${money(rtmPrice)}", 13f, UiTheme.CYAN, bold = true))
        topBar.addView(tLeft)

        val ring = CountdownRingView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64))
            update(s.optInt("left", 10), 10, s.optBoolean("paused"))
        }.also { liveRing = it }
        topBar.addView(ring)
        root.addView(topBar)

        val autoSkipped = s.optInt("autoSkippedOvs", 0)
        if (autoSkipped > 0) {
            val skipCard = card(0x440D2238, UiTheme.CYAN, 14).apply {
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                }
            }
            skipCard.addView(label("Skipped $autoSkipped Overseas player(s) automatically — all franchises full on Overseas!", 11.5f, UiTheme.CYAN, bold = true, center = true))
            root.addView(skipCard)
        }

        val rtmCard = card(UiTheme.BG_CARD_ALT, UiTheme.GOLD, 18)
        rtmCard.addView(
            avatarFor(p, shimmer = true, showRating = false).apply {
                layoutParams = LinearLayout.LayoutParams(dp(116), dp(148)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(12)
                }
            }
        )

        when (phase) {
            "RTM_ASK" -> {
                rtmCard.addView(label("$rtmTeamCode can match ${money(rtmPrice)} using an RTM card!", 16f, UiTheme.GOLD_LIGHT, bold = true, center = true))
                rtmCard.addView(space(12))
                if (myId == rtmTeamId) {
                    rtmCard.addView(actionButton("USE RTM CARD (${money(rtmPrice)})", UiTheme.GOLD, Color.BLACK) {
                        sendRtm(true)
                    })
                    rtmCard.addView(actionButton("DECLINE RTM (Let $winnerTeam Keep)", UiTheme.BG_SURFACE, UiTheme.CRIMSON, UiTheme.CRIMSON) {
                        sendRtm(false)
                    })
                } else {
                    rtmCard.addView(label("Waiting for $rtmTeamCode to decide...", 14f, UiTheme.TEXT_SECONDARY, center = true))
                }
            }
            "RTM_COUNTER" -> {
                rtmCard.addView(label("$rtmTeamCode triggered RTM!", 17f, UiTheme.GOLD, bold = true, center = true))
                rtmCard.addView(label("$winnerTeam gets ONE final counter-raise above ${money(rtmPrice)}", 13.5f, UiTheme.TEXT_SECONDARY, center = true).apply {
                    setPadding(0, dp(4), 0, dp(12))
                })
                if (myId == winnerId) {
                    val step = engine.nextIncrement(rtmPrice, true)
                    val p1 = rtmPrice + step
                    val p2 = rtmPrice + maxOf(100, step * 2)
                    val p3 = rtmPrice + maxOf(200, step * 4)
                    rtmCard.addView(actionButton("RAISE TO ${money(p1)}", UiTheme.EMERALD, Color.BLACK) { sendRtm(true, p1) })
                    rtmCard.addView(actionButton("RAISE TO ${money(p2)}", UiTheme.CYAN, Color.BLACK) { sendRtm(true, p2) })
                    rtmCard.addView(actionButton("RAISE TO ${money(p3)}", UiTheme.GOLD, Color.BLACK) { sendRtm(true, p3) })
                    rtmCard.addView(actionButton("NO RAISE (Let $rtmTeamCode Take)", UiTheme.BG_SURFACE, UiTheme.CRIMSON, UiTheme.CRIMSON) {
                        sendRtm(false)
                    })
                } else {
                    rtmCard.addView(label("Waiting for $winnerTeam's counter-raise...", 14f, UiTheme.TEXT_SECONDARY, center = true))
                }
            }
            "RTM_FINAL" -> {
                rtmCard.addView(label("$winnerTeam counter-raised to ${money(rtmPrice)}!", 17f, UiTheme.CYAN, bold = true, center = true))
                rtmCard.addView(label("$rtmTeamCode: match ${money(rtmPrice)} or let go?", 13.5f, UiTheme.TEXT_SECONDARY, center = true).apply {
                    setPadding(0, dp(4), 0, dp(12))
                })
                if (myId == rtmTeamId) {
                    rtmCard.addView(actionButton("MATCH ${money(rtmPrice)} (USE RTM)", UiTheme.GOLD, Color.BLACK) {
                        sendRtm(true)
                    })
                    rtmCard.addView(actionButton("LET GO TO $winnerTeam", UiTheme.BG_SURFACE, UiTheme.CRIMSON, UiTheme.CRIMSON) {
                        sendRtm(false)
                    })
                } else {
                    rtmCard.addView(label("Waiting for $rtmTeamCode's final call...", 14f, UiTheme.TEXT_SECONDARY, center = true))
                }
            }
        }

        UiTheme.animateEnter(rtmCard, 0)
        root.addView(rtmCard)
    }

    private fun populateTeamCards(container: LinearLayout) {
        container.removeAllViews()
        val showRatings = isRatingVisible()
        val standings = engine.evaluateTeams()
        standings.forEach { st ->
            val tMeta = engine.teamMeta[st.teamCode]
            val pColor = tMeta?.primaryColor ?: UiTheme.CYAN
            val connected = st.isAi || st.memberId == myId || !host || transport?.peers?.any { it.id == st.memberId } == true

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = UiTheme.glassCard(
                    if (st.memberId == myId) UiTheme.BG_CARD_ALT else UiTheme.BG_CARD,
                    if (st.memberId == myId) pColor else UiTheme.BORDER_SUBTLE,
                    1,
                    14,
                    this@MainActivity
                )
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(8) }
                UiTheme.attachHoverAndPress(this, hoverGlowColor = pColor, normalStrokeColor = if (st.memberId == myId) pColor else UiTheme.BORDER_SUBTLE)
                setOnClickListener { showMemberSquadDialog(st, showRatings) }
            }

            row.addView(pill(st.teamCode, pColor, if (st.teamCode == "CSK") Color.BLACK else Color.WHITE).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { rightMargin = dp(10) }
            })

            val mid = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val aiTag = if (st.isAi) " [AI]" else ""
            mid.addView(label("${st.ownerName}$aiTag${if (!connected) " (offline)" else ""}", 14f, UiTheme.TEXT_PRIMARY, bold = true))
            val rtmInfo = if (engine.rtmEnabled()) " • RTM:${st.rtmLeft}" else ""
            mid.addView(
                label(
                    "Sq ${st.squadSize}/${engine.maxSquad()} (${st.overseasCount}/${engine.maxOverseas()} OVS)$rtmInfo",
                    11f,
                    UiTheme.TEXT_MUTED
                )
            )
            if (st.squadSize > 0) {
                val avgTxt = "%.1f".format(Locale.US, st.squadAvgRating)
                val ratingLine = if (showRatings) {
                    "Total ★${st.squadRatingSum} • Avg ★$avgTxt • Power ${st.powerScore} pts"
                } else {
                    "Team Total ★${st.squadRatingSum} • Avg ★$avgTxt"
                }
                mid.addView(label(ratingLine, 11f, UiTheme.GOLD_LIGHT, bold = true).apply {
                    setPadding(0, dp(2), 0, 0)
                })
            }
            val startPurse = if (engine.state.optString("mode") == Engine.MODE_MINI) {
                tMeta?.preAuctionPurseLakhs ?: 6400
            } else {
                engine.state.optInt("budget", 12500)
            }
            val bar = PurseBarView(this, pColor).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)).apply {
                    topMargin = dp(5)
                    rightMargin = dp(8)
                }
                setProgress(st.purseLeft.toFloat() / maxOf(1, startPurse).toFloat())
            }
            mid.addView(bar)
            row.addView(mid)

            row.addView(label(money(st.purseLeft), 13.5f, UiTheme.EMERALD, bold = true))
            container.addView(row)
        }
    }

    private fun showMemberSquadDialog(st: TeamStanding, showRatings: Boolean = isRatingVisible()) {
        val m = engine.members().optJSONObject(st.memberId) ?: return
        val squad = m.optJSONArray("squad") ?: JSONArray()
        val meta = engine.teamMeta[st.teamCode]

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(UiTheme.BG_SURFACE)
        }
        box.addView(label("${meta?.fullName ?: st.teamCode} (${st.ownerName})", 18f, UiTheme.TEXT_PRIMARY, bold = true))
        val subTxt = if (showRatings) {
            "Purse Left: ${money(st.purseLeft)}  •  Power: ${st.powerScore}  •  Total ★${st.squadRatingSum}  •  Avg ★${"%.1f".format(Locale.US, st.squadAvgRating)}"
        } else if (st.squadSize > 0) {
            "Purse: ${money(st.purseLeft)}  •  Total ★${st.squadRatingSum}  •  Avg ★${"%.1f".format(Locale.US, st.squadAvgRating)}  •  Player ratings hidden"
        } else {
            "Purse Left: ${money(st.purseLeft)}  •  Squad: 0/${engine.maxSquad()}  •  Player ratings hidden"
        }
        box.addView(label(subTxt, 12f, UiTheme.GOLD_LIGHT).apply { setPadding(0, dp(4), 0, dp(6)) })

        val advisorNotes = engine.squadAdvisorNotes(st)
        val advBox = card(UiTheme.BG_CARD, UiTheme.CYAN, 10).apply { setPadding(dp(10), dp(8), dp(10), dp(8)) }
        advBox.addView(label("SQUAD ADVISOR: ${advisorNotes.joinToString(" • ")}", 11f, UiTheme.CYAN, bold = true))
        box.addView(advBox)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (squad.length() == 0) {
            list.addView(label("No players bought yet.", 14f, UiTheme.TEXT_MUTED, center = true))
        } else {
            val rawItems = (0 until squad.length()).map { squad.getJSONObject(it) }
            val items = if (showRatings) {
                rawItems.sortedByDescending { it.optInt("rating", 75) }
            } else {
                rawItems
            }
            items.forEachIndexed { idxItem, p ->
                val inXi = showRatings && (p.optString("name") in st.playingXiNames)
                val isCap = showRatings && idxItem == 0 && inXi
                val itemRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = UiTheme.roundedCard(UiTheme.BG_CARD, if (inXi) UiTheme.EMERALD else UiTheme.BORDER_SUBTLE, 1, 10, this@MainActivity)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = dp(6) }
                }
                if (showRatings) {
                    itemRow.addView(label(if (isCap) "(C)" else if (inXi) "XI" else "BN", 10.5f, if (isCap) UiTheme.GOLD else if (inXi) UiTheme.EMERALD else UiTheme.TEXT_MUTED, bold = true).apply {
                        setPadding(0, 0, dp(8), 0)
                    })
                }
                val rtmTag = if (p.optBoolean("rtm", false)) " [RTM]" else ""
                itemRow.addView(label("${p.optString("name")} (${p.optString("role")})$rtmTag", 13f, UiTheme.TEXT_PRIMARY, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                val rightTxt = if (showRatings) "★${p.optInt("rating", 75)} • ${money(p.optInt("price"))}" else money(p.optInt("price"))
                itemRow.addView(label(rightTxt, 12f, UiTheme.GOLD, bold = true))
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
        val usedRtm = last.optBoolean("rtm", false)
        val tMeta = engine.teamMeta[soldTeam]

        val (root, celebration) = newStage("AUCTION_RESULT", withCelebration = isSold)
        if (isSold && tMeta != null) {
            celebration?.burst(intArrayOf(tMeta.primaryColor, tMeta.accentColor, UiTheme.GOLD, Color.WHITE))
        }

        val banner = card(UiTheme.BG_CARD, if (isSold) (tMeta?.primaryColor ?: UiTheme.EMERALD) else UiTheme.CRIMSON, 22).apply {
            setPadding(dp(20), dp(28), dp(20), dp(28))
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val stampText = when {
            !isSold -> "UNSOLD"
            usedRtm -> "SOLD VIA RTM!"
            else -> "HAMMER DOWN • SOLD!"
        }
        val stamp = pill(
            stampText,
            if (!isSold) UiTheme.CRIMSON else if (usedRtm) UiTheme.GOLD else UiTheme.EMERALD,
            if (!isSold) Color.WHITE else Color.BLACK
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
        banner.addView(label("${last.optString("role")} • ${last.optString("country")}", 14f, UiTheme.TEXT_SECONDARY, center = true).apply {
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

        val standingsBox = card(UiTheme.BG_CARD, UiTheme.BORDER_SUBTLE, 16)
        standingsBox.addView(label("ALL FRANCHISES • TEAM RATINGS (POST-BID)", 11.5f, UiTheme.CYAN, bold = true).apply {
            setPadding(0, 0, 0, dp(8))
        })
        val teamList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        populateTeamCards(teamList)
        standingsBox.addView(teamList)
        UiTheme.animateEnter(standingsBox, 120)
        root.addView(standingsBox)
    }

    // ==================== END-OF-AUCTION RATINGS REVEAL & WINNER ====================

    private fun renderWinnerLeaderboard() {
        val standings = engine.evaluateTeams()
        val awards = engine.computeAwards(standings)
        val champ = awards.champion
        val champMeta = champ?.let { engine.teamMeta[it.teamCode] }

        val (root, celebration) = newStage("AUCTION_DONE", withCelebration = champ != null)
        if (champ != null && champMeta != null) {
            celebration?.burst(intArrayOf(champMeta.primaryColor, champMeta.accentColor, UiTheme.GOLD, UiTheme.EMERALD, Color.WHITE))
        }

        val hero = card(UiTheme.BG_CARD, UiTheme.GOLD, 22).apply {
            background = UiTheme.gradientCard(
                intArrayOf(0xFF2B2108.toInt(), 0xFF131C31.toInt(), 0xFF0A1020.toInt()),
                UiTheme.GOLD, 2, 22, this@MainActivity
            )
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(22), dp(18), dp(22))
        }
        hero.addView(pill("RATINGS REVEALED • CHAMPION CROWNED", 0x44FFB800, UiTheme.GOLD_LIGHT))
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
                    background = UiTheme.roundedCard(0x7705070E, UiTheme.GOLD, 1, 10, this@MainActivity)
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
                    "Scoring: Top 11 Playing XI Rating (max 4 OVS) + Bench Depth + Role Balance (+25 each for ${engine.roleBounds().summaryText()})",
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

        root.addView(label("FINAL CHAMPIONSHIP STANDINGS (TAP TEAM FOR PLAYING XI)", 12f, UiTheme.GOLD, bold = true).apply {
            setPadding(dp(4), dp(4), 0, dp(8))
        })
        standings.forEachIndexed { idx, st ->
            val meta = engine.teamMeta[st.teamCode]
            val pColor = meta?.primaryColor ?: UiTheme.CYAN
            val row = card(if (idx == 0) UiTheme.BG_CARD_ALT else UiTheme.BG_CARD, if (idx == 0) UiTheme.GOLD else UiTheme.BORDER_SUBTLE, 14).apply {
                UiTheme.attachHoverAndPress(this, hoverGlowColor = if (idx == 0) UiTheme.GOLD else pColor, normalStrokeColor = if (idx == 0) UiTheme.GOLD else UiTheme.BORDER_SUBTLE)
                UiTheme.animateEnter(this, minOf(120L + idx * 50L, 400L))
                setOnClickListener { showMemberSquadDialog(st, showRatings = true) }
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
            top.addView(label("${st.ownerName}${if (st.isAi) " [AI]" else ""}", 15.5f, UiTheme.TEXT_PRIMARY, bold = true).apply {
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
        root.addView(actionButton("View Full Auction Log", UiTheme.BG_CARD_ALT, UiTheme.GOLD_LIGHT, UiTheme.GOLD) {
            showAuctionLog()
        })
        root.addView(actionButton("Back to Home", UiTheme.BG_CARD_ALT, UiTheme.TEXT_PRIMARY, UiTheme.BORDER_SUBTLE) {
            showHome()
        })
    }

    // ==================== MODALS: AUCTION LOG, UPCOMING SETS & COMPARE ====================

    private fun showAuctionLog() {
        val sales = engine.state.optJSONArray("sales") ?: JSONArray()
        val showRatings = isRatingVisible()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(UiTheme.BG_SURFACE)
        }
        box.addView(label("AUCTION LOG (${sales.length()} PROCESSED)", 17f, UiTheme.GOLD, bold = true))
        box.addView(space(8))
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(340))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (sales.length() == 0) {
            list.addView(label("No players sold or unsold yet.", 13f, UiTheme.TEXT_MUTED, center = true))
        } else {
            for (i in sales.length() - 1 downTo 0) {
                val item = sales.getJSONObject(i)
                val t = item.optString("team", "UNSOLD")
                val sold = t != "UNSOLD"
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    background = UiTheme.roundedCard(UiTheme.BG_CARD, if (sold) UiTheme.BORDER_SUBTLE else UiTheme.CRIMSON, 1, 10, this@MainActivity)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { bottomMargin = dp(6) }
                }
                val rStr = if (showRatings) " ★${item.optInt("rating")}" else ""
                row.addView(label("${item.optString("player")} (${item.optString("role")}$rStr)", 13f, UiTheme.TEXT_PRIMARY, bold = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                val rtm = if (item.optBoolean("rtm", false)) " RTM" else ""
                row.addView(
                    label(
                        if (sold) "$t$rtm • ${money(item.optInt("price"))}" else "UNSOLD",
                        12f,
                        if (sold) UiTheme.EMERALD else UiTheme.CRIMSON,
                        bold = true
                    )
                )
                list.addView(row)
            }
        }
        scroll.addView(list)
        box.addView(scroll)
        AlertDialog.Builder(this).setView(box).setPositiveButton("Close", null).show()
    }

    private fun showUpcomingSetsDialog() {
        val groups = engine.upcomingBySet()
        val showRatings = isRatingVisible()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(UiTheme.BG_SURFACE)
        }
        box.addView(label("UPCOMING PLAYERS BY SET", 18f, UiTheme.GOLD, bold = true))
        box.addView(
            label(
                "Current & future sets • Random draw order within each set • Ratings hidden!",
                11.5f,
                UiTheme.CYAN
            ).apply { setPadding(0, dp(3), 0, dp(10)) }
        )

        if (groups.isEmpty()) {
            box.addView(label("No remaining upcoming players in this auction.", 13.5f, UiTheme.TEXT_MUTED, center = true))
            AlertDialog.Builder(this).setView(box).setPositiveButton("Close", null).show()
            return
        }

        var selectedSet = groups.first().setCode
        val tabsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        val tabsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabsScroll.addView(tabsRow)
        box.addView(tabsScroll)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(360))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        box.addView(scroll)

        fun renderSelectedGroup() {
            list.removeAllViews()
            val g = groups.firstOrNull { it.setCode == selectedSet } ?: groups.first()
            val badgeText = if (g.isCurrentSet) "CURRENT SET • ${g.players.size} REMAINING" else "FUTURE SET • ${g.players.size} PLAYERS"
            list.addView(
                pill("${g.setCode}: ${g.setTitle}  •  $badgeText", 0x33FFB800, UiTheme.GOLD_LIGHT).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(8)
                    }
                }
            )
            g.players.forEachIndexed { idx, p ->
                list.addView(buildPlayerListCard(p, showIplPrice = false, animDelay = minOf(idx * 15L, 140L), showRating = showRatings))
            }
        }

        val tabViews = mutableMapOf<String, TextView>()
        groups.forEachIndexed { idx, g ->
            val tag = if (g.isCurrentSet) "${g.setCode} (${g.players.size}) ★" else "${g.setCode} (${g.players.size})"
            val chip = pill(
                tag,
                if (g.setCode == selectedSet) UiTheme.GOLD else UiTheme.BG_CARD,
                if (g.setCode == selectedSet) Color.BLACK else UiTheme.TEXT_SECONDARY
            ).apply {
                textSize = 11f
                setPadding(dp(11), dp(7), dp(11), dp(7))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (idx < groups.size - 1) rightMargin = dp(6)
                }
                UiTheme.attachHoverAndPress(this, hoverGlowColor = UiTheme.GOLD)
                setOnClickListener {
                    selectedSet = g.setCode
                    tabViews.forEach { (k, v) ->
                        val sel = k == selectedSet
                        v.background = UiTheme.roundedCard(if (sel) UiTheme.GOLD else UiTheme.BG_CARD, UiTheme.BORDER_SUBTLE, 1, 18, this@MainActivity)
                        v.setTextColor(if (sel) Color.BLACK else UiTheme.TEXT_SECONDARY)
                    }
                    renderSelectedGroup()
                }
            }
            tabViews[g.setCode] = chip
            tabsRow.addView(chip)
        }
        renderSelectedGroup()

        AlertDialog.Builder(this)
            .setView(box)
            .setPositiveButton("Close", null)
            .show()
    }

    private fun showComparePicker() {
        val names = (0 until engine.players.length()).map {
            val p = engine.players.getJSONObject(it)
            "${p.optString("name")} (${p.optString("iplTeam")} • ★${p.optInt("rating")})"
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setBackgroundColor(UiTheme.BG_SURFACE)
        }
        box.addView(label("COMPARE TWO PLAYERS", 18f, UiTheme.GOLD, bold = true))
        box.addView(space(10))
        box.addView(label("Player A", 12f, UiTheme.CYAN, bold = true))
        val spinA = spinner(names, 0)
        box.addView(spinA)
        box.addView(label("Player B", 12f, UiTheme.EMERALD, bold = true))
        val spinB = spinner(names, minOf(1, names.size - 1))
        box.addView(spinB)

        AlertDialog.Builder(this)
            .setView(box)
            .setPositiveButton("Compare Now") { _, _ ->
                val a = engine.players.getJSONObject(spinA.selectedItemPosition)
                val b = engine.players.getJSONObject(spinB.selectedItemPosition)
                showCompareResult(a, b)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showCompareResult(a: JSONObject, b: JSONObject) {
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(UiTheme.BG_SURFACE)
        }
        scroll.addView(box)

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(a, b).forEachIndexed { idx, p ->
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx == 0) rightMargin = dp(8)
                }
            }
            col.addView(avatarFor(p, shimmer = true, showRating = true).apply {
                layoutParams = LinearLayout.LayoutParams(dp(92), dp(118)).apply { bottomMargin = dp(6) }
            })
            col.addView(label(p.optString("name"), 14.5f, UiTheme.TEXT_PRIMARY, bold = true, center = true))
            col.addView(label("${p.optString("role")} • ★${p.optInt("rating")}", 12f, UiTheme.GOLD, bold = true, center = true))
            top.addView(col)
        }
        box.addView(top)
        box.addView(space(10))

        val rA = a.optInt("rating")
        val rB = b.optInt("rating")
        val verdict = when {
            rA > rB -> "Verdict: ${a.optString("name")} leads by +${rA - rB} OVR"
            rB > rA -> "Verdict: ${b.optString("name")} leads by +${rB - rA} OVR"
            else -> "Verdict: Dead Even (${rA} OVR each)"
        }
        box.addView(card(UiTheme.BG_CARD, UiTheme.GOLD, 12).apply {
            addView(label(verdict, 13.5f, UiTheme.GOLD_LIGHT, bold = true, center = true))
        })

        val iplA = a.optJSONObject("ipl") ?: JSONObject()
        val iplB = b.optJSONObject("ipl") ?: JSONObject()
        val intlA = a.optJSONObject("intl") ?: JSONObject()
        val intlB = b.optJSONObject("intl") ?: JSONObject()

        val rows = listOf(
            Triple("Overall Rating", "${rA}", "${rB}"),
            Triple("2026 / Auction", money(a.optInt("price")), money(b.optInt("price"))),
            Triple("IPL Matches", "${iplA.optInt("m")}", "${iplB.optInt("m")}"),
            Triple("IPL Runs", "${iplA.optInt("r")}", "${iplB.optInt("r")}"),
            Triple("IPL Strike Rate", "%.1f".format(Locale.US, iplA.optDouble("sr")), "%.1f".format(Locale.US, iplB.optDouble("sr"))),
            Triple("IPL Wickets", "${iplA.optInt("w")}", "${iplB.optInt("w")}"),
            Triple("Intl Matches", "${intlA.optInt("m")}", "${intlB.optInt("m")}"),
            Triple("Intl Runs", "${intlA.optInt("r")}", "${intlB.optInt("r")}"),
            Triple("Intl Wickets", "${intlA.optInt("w")}", "${intlB.optInt("w")}")
        )
        rows.forEach { (metric, va, vb) ->
            val rView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = UiTheme.roundedCard(UiTheme.BG_CARD, UiTheme.BORDER_SUBTLE, 1, 10, this@MainActivity)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = dp(6) }
            }
            rView.addView(label(va, 13f, UiTheme.CYAN, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            rView.addView(label(metric, 11.5f, UiTheme.TEXT_MUTED, bold = true, center = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f)
            })
            rView.addView(label(vb, 13f, UiTheme.EMERALD, bold = true).apply {
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            box.addView(rView)
        }

        AlertDialog.Builder(this).setView(scroll).setPositiveButton("Close", null).show()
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
