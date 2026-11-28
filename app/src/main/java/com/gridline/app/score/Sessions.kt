package com.gridline.app.score

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A lesson run: every attempt in the order it happened. */
class Session(val id: Long, val lessonId: String, val startedAt: Long, val attempts: MutableList<Attempt> = ArrayList()) {
    val day: LocalDate get() = Instant.ofEpochMilli(startedAt).atZone(ZoneId.systemDefault()).toLocalDate()
}

/** Sessions as one JSON file each under app storage, so a Short can be made from them later, offline. */
class Sessions(context: Context) {
    private val dir = File(context.filesDir, "sessions").apply { mkdirs() }

    fun save(s: Session) {
        val tmp = File(dir, "${s.id}.json.tmp")
        tmp.writeText(sessionToJson(s).toString())
        tmp.renameTo(File(dir, "${s.id}.json"))
    }

    fun all(): List<Session> =
        (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull { f -> try { sessionFromJson(JSONObject(f.readText())) } catch (_: Exception) { null } }
            .sortedBy { it.startedAt }

    fun forDay(day: LocalDate): List<Session> = all().filter { it.day == day }

    companion object {
        fun sessionToJson(s: Session) = JSONObject().apply {
            put("id", s.id)
            put("lesson", s.lessonId)
            put("startedAt", s.startedAt)
            put("attempts", JSONArray().apply { s.attempts.forEach { put(attemptToJson(it)) } })
        }

        fun sessionFromJson(o: JSONObject): Session {
            val arr = o.getJSONArray("attempts")
            val list = ArrayList<Attempt>()
            for (i in 0 until arr.length()) list.add(attemptFromJson(arr.getJSONObject(i)))
            return Session(o.getLong("id"), o.optString("lesson"), o.getLong("startedAt"), list)
        }

        fun attemptToJson(a: Attempt) = JSONObject().apply {
            put("id", a.id)
            put("task", a.task.name)
            put("w", a.canvasW)
            put("h", a.canvasH)
            put("guides", guidesToJson(a.guides))
            // Points packed as flat arrays: x, y, t, p.
            val xs = JSONArray(); val ys = JSONArray(); val ts = JSONArray(); val ps = JSONArray()
            for (p in a.points) {
                xs.put(round1(p.x)); ys.put(round1(p.y)); ts.put(p.tMs); ps.put(round3(p.p))
            }
            put("x", xs); put("y", ys); put("t", ts); put("p", ps)
            put("breaks", JSONArray(a.breaks))
            put("appScore", a.appScore)
            put("startedAt", a.startedAt)
            put("lesson", a.lessonId)
        }

        fun attemptFromJson(o: JSONObject): Attempt {
            val xs = o.getJSONArray("x"); val ys = o.getJSONArray("y")
            val ts = o.getJSONArray("t"); val ps = o.getJSONArray("p")
            val pts = List(xs.length()) { i ->
                Pt(xs.getDouble(i).toFloat(), ys.getDouble(i).toFloat(), ts.getLong(i), ps.getDouble(i).toFloat())
            }
            val br = o.optJSONArray("breaks")
            val breaks = if (br == null) listOf(0) else List(br.length()) { br.getInt(it) }
            return Attempt(
                o.getLong("id"), TaskType.valueOf(o.getString("task")), o.getInt("w"), o.getInt("h"),
                guidesFromJson(o.getJSONObject("guides")), pts, breaks, o.optInt("appScore"),
                o.optLong("startedAt"), o.optString("lesson"),
            )
        }

        private fun round1(v: Float) = Math.round(v * 10) / 10.0
        private fun round3(v: Float) = Math.round(v * 1000) / 1000.0

        private fun dotsJson(ds: List<Dot>) = JSONArray().apply { ds.forEach { put(JSONArray(listOf(it.x, it.y, it.r))) } }
        private fun segsJson(ss: List<Seg>) = JSONArray().apply { ss.forEach { put(JSONArray(listOf(it.x1, it.y1, it.x2, it.y2))) } }
        private fun JSONArray.f(i: Int) = getDouble(i).toFloat()
        private fun dots(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) {
            val d = a.getJSONArray(it); Dot(d.f(0), d.f(1), d.f(2))
        }
        private fun segs(a: JSONArray?) = if (a == null) emptyList() else List(a.length()) {
            val d = a.getJSONArray(it); Seg(d.f(0), d.f(1), d.f(2), d.f(3))
        }

        fun guidesToJson(g: Guides) = JSONObject().apply {
            put("dots", dotsJson(g.dots))
            g.ref?.let { put("ref", segsJson(listOf(it))) }
            g.circle?.let { put("circle", JSONArray(listOf(it.cx, it.cy, it.r))) }
            g.ellipse?.let { put("ellipse", JSONArray(listOf(it.cx, it.cy, it.rx, it.ry, it.angle))) }
            put("vps", dotsJson(g.vps))
            g.horizonY?.let { put("horizon", it.toDouble()) }
            put("given", segsJson(g.given))
            put("solution", segsJson(g.solution))
            put("onePoint", g.onePoint)
        }

        fun guidesFromJson(o: JSONObject) = Guides(
            dots = dots(o.optJSONArray("dots")),
            ref = segs(o.optJSONArray("ref")).firstOrNull(),
            circle = o.optJSONArray("circle")?.let { CircleG(it.f(0), it.f(1), it.f(2)) },
            ellipse = o.optJSONArray("ellipse")?.let { EllipseG(it.f(0), it.f(1), it.f(2), it.f(3), it.f(4)) },
            vps = dots(o.optJSONArray("vps")),
            horizonY = if (o.has("horizon")) o.getDouble("horizon").toFloat() else null,
            given = segs(o.optJSONArray("given")),
            solution = segs(o.optJSONArray("solution")),
            onePoint = o.optBoolean("onePoint"),
        )
    }
}
