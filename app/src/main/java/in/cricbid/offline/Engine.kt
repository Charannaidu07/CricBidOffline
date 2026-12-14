package `in`.cricbid.offline

import org.json.JSONObject
import org.json.JSONArray

class Engine(val players: JSONArray) {
    val teams = listOf("CSK","RCB","MI","SRH","KKR","DC","GT","RR","PBKS","LSG")
    var state = JSONObject()
    fun reset(budget: Int, seconds: Int, mode: String, code: String) {
        state = JSONObject().put("code",code).put("budget",budget).put("seconds",seconds).put("mode",mode)
            .put("phase","LOBBY").put("index",0).put("price",0).put("leader","").put("left",seconds).put("rev",0)
            .put("members",JSONObject()).put("sales",JSONArray()).put("passed",JSONArray()).put("paused",false)
            .put("queue",JSONArray((0 until players.length()).toList()))
    }
    fun members() = state.getJSONObject("members")
    fun player(): JSONObject? = state.optJSONArray("queue")?.optInt(state.optInt("index"),-1)?.let { players.optJSONObject(it) }
    fun join(id:String,name:String,team:String):String? {
        if(members().has(id)) return null
        if(state.optString("phase")!="LOBBY") return "Auction already started"
        if(team !in teams || members().keys().asSequence().any { members().getJSONObject(it).optString("team")==team }) return "Team unavailable"
        members().put(id,JSONObject().put("name",name.take(30)).put("team",team).put("purse",state.getInt("budget")).put("squad",JSONArray()))
        return null
    }
    fun start():String? { if(state.optString("phase")!="LOBBY") return "Already started"; if(members().length()<2) return "Need two teams"; next(false); return null }
    fun next(advance:Boolean=true) {
        if(advance) state.put("index",state.getInt("index")+1)
        val p=player(); state.put("phase",if(p==null) "DONE" else "LIVE").put("price",p?.optInt("base")?:0).put("leader","").put("left",state.getInt("seconds")).put("passed",JSONArray())
    }
    fun bid(id:String, expected:Int, index:Int):String? {
        if(state.optString("phase")!="LIVE" || state.optBoolean("paused")) return "Auction not active"
        if(index!=state.getInt("index") || expected!=state.getInt("price")) return "Bid changed; try again"
        val m=members().optJSONObject(id)?:return "Not joined"
        if(state.optString("leader")==id) return "Already leading"
        if((0 until state.getJSONArray("passed").length()).any {state.getJSONArray("passed").optString(it)==id}) return "You passed"
        val price=expected+if(state.optString("leader").isEmpty()) 0 else if(expected<200) 10 else if(expected<1000) 25 else 50
        if(m.getInt("purse")<price || m.getJSONArray("squad").length()>=25) return "Purse or squad limit"
        state.put("price",price).put("leader",id).put("left",state.getInt("seconds")); return null
    }
    fun pass(id:String) { if(state.optString("phase")=="LIVE" && state.optString("leader")!=id && members().has(id)) state.getJSONArray("passed").put(id) }
    fun sell() {
        if(state.optString("phase")!="LIVE") return
        val id=state.optString("leader"); val p=player()?:return; val price=state.getInt("price")
        if(id.isNotEmpty()) { val m=members().getJSONObject(id); m.put("purse",m.getInt("purse")-price); m.getJSONArray("squad").put(JSONObject().put("name",p.getString("name")).put("price",price).put("role",p.getString("role"))) }
        state.getJSONArray("sales").put(JSONObject().put("player",p.getString("name")).put("team",members().optJSONObject(id)?.optString("team")?:"UNSOLD").put("price",if(id.isEmpty()) 0 else price).put("playerId",state.getJSONArray("queue").getInt(state.getInt("index"))))
        state.put("phase","RESULT").put("left",3)
    }
    fun tick():Boolean { if(state.optBoolean("paused")) return false; if(state.optString("phase") !in listOf("LIVE","RESULT")) return false; state.put("left",state.getInt("left")-1); if(state.getInt("left")<=0) { if(state.getString("phase")=="LIVE") sell() else next() }; return true }
    fun retryUnsold() { if(state.optString("phase")!="DONE") return; val sales=state.getJSONArray("sales"); val latest=linkedMapOf<Int,String>(); for(i in 0 until sales.length()) { val s=sales.getJSONObject(i); latest[s.getInt("playerId")]=s.getString("team") }; val q=latest.filterValues {it=="UNSOLD"}.keys.toList(); if(q.isNotEmpty()) {state.put("queue",JSONArray(q)).put("index",0); next(false)} }
}
