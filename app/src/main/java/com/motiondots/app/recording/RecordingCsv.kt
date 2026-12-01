package com.motiondots.app.recording

/**
 * CSV format (version 1):
 *
 *   # MotionDots recording v1
 *   # key=value            (metadata lines, any number)
 *   t_ms,ax,ay,az,gx,gy,gz,fwd,lat,feltF,feltL,conf,marker
 *   <sample rows: 12 numeric columns, marker column empty>
 *   <marker rows: t_ms, then 11 empty numeric columns, then the label>
 *
 * Units: accelerometer m/s^2, gyroscope rad/s, t_ms sensor-event time in milliseconds.
 */
object RecordingCsv {
    const val HEADER = "t_ms,ax,ay,az,gx,gy,gz,fwd,lat,feltF,feltL,conf,marker"
    const val MAGIC = "# MotionDots recording v1"

    fun toCsv(rec: Recording): String {
        val sb = StringBuilder(rec.samples.size * 90 + 512)
        sb.append(MAGIC).append('\n')
        for ((k, v) in rec.meta) sb.append("# ").append(k).append('=').append(v.replace('\n', ' ')).append('\n')
        sb.append(HEADER).append('\n')
        // Interleave markers at the right place: a marker belongs after the sample with the same tMs.
        var mi = 0
        val markers = rec.markers.sortedBy { it.tMs }
        for (s in rec.samples) {
            sb.append(s.tMs).append(',')
                .append(s.ax).append(',').append(s.ay).append(',').append(s.az).append(',')
                .append(s.gx).append(',').append(s.gy).append(',').append(s.gz).append(',')
                .append(s.forward).append(',').append(s.lateral).append(',')
                .append(s.feltForward).append(',').append(s.feltLateral).append(',')
                .append(s.confidence).append(",\n")
            while (mi < markers.size && markers[mi].tMs <= s.tMs) { appendMarker(sb, markers[mi]); mi++ }
        }
        while (mi < markers.size) { appendMarker(sb, markers[mi]); mi++ }
        return sb.toString()
    }

    private fun appendMarker(sb: StringBuilder, m: Marker) {
        sb.append(m.tMs).append(",,,,,,,,,,,,").append(m.label).append('\n')
    }

    fun parse(text: String): Recording {
        val meta = LinkedHashMap<String, String>()
        val samples = ArrayList<RecordedSample>()
        val markers = ArrayList<Marker>()
        for (raw in text.lineSequence()) {
            val line = raw.trimEnd('\r')
            if (line.isBlank()) continue
            if (line.startsWith("#")) {
                val body = line.removePrefix("#").trim()
                val eq = body.indexOf('=')
                if (eq > 0) meta[body.substring(0, eq).trim()] = body.substring(eq + 1).trim()
                continue
            }
            if (line.startsWith("t_ms")) continue
            val c = line.split(',')
            if (c.size < 13) continue
            val t = c[0].toLongOrNull() ?: continue
            if (c[1].isEmpty()) { markers.add(Marker(t, c[12])); continue }
            samples.add(
                RecordedSample(
                    t, c[1].toFloat(), c[2].toFloat(), c[3].toFloat(), c[4].toFloat(), c[5].toFloat(), c[6].toFloat(),
                    c[7].toFloat(), c[8].toFloat(), c[9].toFloat(), c[10].toFloat(), c[11].toFloat()
                )
            )
        }
        return Recording(meta, samples, markers)
    }
}
