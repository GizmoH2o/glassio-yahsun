package com.glasslauncher.tv.live

import android.net.Uri
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.TimeZone

/**
 * A MAG (Stalker) portal: what a MAG box does, from its MAC address. A handshake gives a token; with it, the genres and
 * the channels; each channel's stream address is asked for as it plays (create_link: they expire), so the player
 * resolves "zerotv-mag:<cmd>" on its loading thread (Xtream.resolve). The MAC is the provider's login: never logged.
 */
internal object LiveMag {
    const val SCHEME = "zerotv-mag:"
    private const val UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"

    /** The portal's token, for the endpoint and MAC it was given for (one portal at a time). */
    private var token: String? = null
    private var tokenFor: String? = null

    private val C_END = Regex("/c$")
    private val INDEX_END = Regex("/index\\.html$")
    private val HOST = Regex("^(https?://[^/]+).*$")
    private val NOT_HEX = Regex("[^0-9A-Fa-f]")

    /** The portal's API address for what was typed ("http://host:8080/c/", "…/stalker_portal/c"): the one that answers. */
    @JvmStatic
    @Throws(IOException::class)
    fun endpoint(portal: String?, mac: String?): String {
        var base = Xtream.normalize(portal)
        if (base.isEmpty()) throw IOException(Ui.tr("Preencha o endereço do portal.", "Fill in the portal address."))
        base = base.replaceFirst(C_END, "").replaceFirst(INDEX_END, "")
        val tries = ArrayList<String>()
        if (base.endsWith(".php")) tries.add(base)
        tries.add("$base/portal.php")
        tries.add("$base/server/load.php")
        tries.add("$base/stalker_portal/server/load.php")
        var last: IOException? = null
        for (url in tries) {
            try {
                handshake(url, mac)
                return url
            } catch (e: IOException) {
                last = e
            }
        }
        throw if (last != null && last.message != null && last.message!!.contains("MAC")) last
        else IOException(Ui.tr("O endereço não respondeu como um portal MAG.", "That address didn't answer like a MAG portal."))
    }

    /** Checks the portal and the MAC, as signing in. Background thread. */
    @JvmStatic
    @Throws(IOException::class)
    fun signIn(endpoint: String, mac: String?) {
        val profile = js(call(endpoint, mac, "type=stb&action=get_profile&hd=1&ver=ImageDescription:%200.2.18-r23-250;%20" +
            "ImageDate:%20Thu%20Sep%2013%2011:31:16%20EEST%202018;%20PORTAL%20version:%205.6.1;%20API%20Version:%20JS%20API%20" +
            "version:%20343&num_banks=2&stb_type=MAG250&image_version=218&video_out=hdmi&auth_second_step=1&hw_version=1.7-BD-00" +
            "&not_valid_token=0"))
            ?: throw IOException(Ui.tr("O portal não aceitou este MAC.", "The portal didn't accept this MAC."))
        val blocked = profile.optString("blocked", "0")
        val status = profile.optString("status", "0")
        if ("1" == blocked || (!status.isEmpty() && "0" != status && profile.optInt("id", 0) == 0)) {
            throw IOException(Ui.tr("O portal não aceitou este MAC.", "The portal didn't accept this MAC."))
        }
    }

    /** The genres and channels, in Xtream's saved form ("url" each channel's command). Background thread. */
    @JvmStatic
    @Throws(IOException::class)
    fun fetch(endpoint: String, mac: String?): JSONObject {
        try {
            val genres = jsArray(call(endpoint, mac, "type=itv&action=get_genres"))
            val all = js(call(endpoint, mac, "type=itv&action=get_all_channels"))
            val data = all?.optJSONArray("data")
                ?: throw IOException(Ui.tr("O portal não mandou canais.", "The portal sent no channels."))
            val host = endpoint.replaceFirst(HOST, "\$1")
            val cats = JSONArray()
            val chans = JSONArray()
            var i = 0
            while (genres != null && i < genres.length()) {
                val g = genres.optJSONObject(i)
                if (g != null && "*" != g.optString("id")) {
                    cats.put(JSONObject().put("id", g.optString("id")).put("name", g.optString("title")))
                }
                i++
            }
            for (j in 0 until data.length()) {
                val o = data.optJSONObject(j)
                if (o == null || o.optInt("id", 0) <= 0) continue
                var logo = o.optString("logo", "")
                if (!logo.isEmpty() && !logo.startsWith("http")) logo = host + (if (logo.startsWith("/")) "" else "/stalker_portal/misc/logos/320/") + logo
                chans.put(JSONObject().put("id", o.optInt("id")).put("num", o.optInt("number", j + 1))
                    .put("name", o.optString("name")).put("logo", logo).put("epg", o.optString("xmltv_id", ""))
                    .put("cat", o.optString("tv_genre_id")).put("arch", 0).put("url", o.optString("cmd")))
            }
            return JSONObject().put("categories", cats).put("channels", chans)
        } catch (e: JSONException) {
            throw IOException(Ui.tr("A lista de canais veio num formato inesperado.", "The channel list came in an unexpected format."))
        }
    }

    /** A channel's playable address now, from its command (create_link). Background thread (the player's loader). */
    @JvmStatic
    @Throws(IOException::class)
    fun link(endpoint: String, mac: String?, cmd: String?): String {
        val direct = strip(cmd)
        // Commands with the real address in them (not the portal's placeholder) play as they are.
        if (direct.startsWith("http") && !direct.contains("localhost") && !direct.contains("127.0.0.1")) return direct
        val o = js(call(endpoint, mac, "type=itv&action=create_link&cmd=" + Uri.encode(cmd) +
            "&series=&forced_storage=undefined&disable_ad=0&download=0"))
        val url = if (o == null) "" else strip(o.optString("cmd"))
        if (!url.startsWith("http")) throw IOException("no stream link")
        return url
    }

    /** What's on channel `id` from now on (the portal's short guide). Background thread. */
    @JvmStatic
    @Throws(IOException::class)
    fun programs(endpoint: String, mac: String?, id: Int, limit: Int): MutableList<Xtream.Program> {
        val out = ArrayList<Xtream.Program>()
        val a = jsArray(call(endpoint, mac, "type=itv&action=get_short_epg&ch_id=$id&size=$limit"))
        var i = 0
        while (a != null && i < a.length()) {
            val o = a.optJSONObject(i)
            if (o != null) {
                val p = Xtream.Program()
                p.start = o.optLong("start_timestamp") * 1000
                p.end = o.optLong("stop_timestamp") * 1000
                p.title = o.optString("name")
                p.about = o.optString("descr")
                if (p.end > p.start) {
                    Xtream.mark(p)
                    out.add(p)
                }
            }
            i++
        }
        return out
    }

    private fun strip(cmd: String?): String {
        val s = if (cmd == null) "" else cmd.jtrim()
        val space = s.indexOf(' ')
        return if (space > 0 && !s.substring(0, space).contains("://")) s.substring(space + 1).jtrim() else s
    }

    // MARK: - The portal's API

    @Throws(IOException::class)
    private fun handshake(endpoint: String, mac: String?) {
        val o = parse(request(endpoint, mac, "type=stb&action=handshake&token=&prehash=0", null))
        val t = if (o == null) "" else o.optString("token", "")
        if (t.isEmpty()) throw IOException("no token")
        token = t
        tokenFor = "$endpoint|$mac"
    }

    /** A call with the token (a handshake first, and again once if the token has expired). */
    @Throws(IOException::class)
    private fun call(endpoint: String, mac: String?, query: String): String {
        if (token == null || "$endpoint|$mac" != tokenFor) handshake(endpoint, mac)
        var body = request(endpoint, mac, query, token)
        if (body.contains("Authorization failed") || body.jtrim().isEmpty()) {
            handshake(endpoint, mac)
            body = request(endpoint, mac, query, token)
        }
        return body
    }

    @Throws(IOException::class)
    private fun request(endpoint: String, mac: String?, query: String, bearer: String?): String {
        val c: HttpURLConnection = try {
            URL("$endpoint?$query&JsHttpRequest=1-xml").openConnection() as HttpURLConnection
        } catch (e: IllegalArgumentException) {
            throw IOException(Ui.tr("Endereço do portal inválido.", "That portal address isn't valid."))
        }
        c.connectTimeout = 10000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("X-User-Agent", "Model: MAG250; Link: WiFi")
        c.setRequestProperty("Cookie", "mac=" + Uri.encode(mac!!.uppercase()) + "; stb_lang=en; timezone=" +
            Uri.encode(TimeZone.getDefault().id))
        if (bearer != null) c.setRequestProperty("Authorization", "Bearer $bearer")
        try {
            val code = c.responseCode
            if (code != 200) throw IOException(Ui.tr("O servidor respondeu com o erro ", "The server answered with error ") + code + ".")
            c.inputStream.use { input -> return Xtream.read(input) }
        } catch (e: UnknownHostException) {
            throw IOException(Ui.tr("Não deu para falar com o servidor. Confira o endereço.", "Couldn't reach the server. Check the address."))
        } catch (e: ConnectException) {
            throw IOException(Ui.tr("Não deu para falar com o servidor. Confira o endereço.", "Couldn't reach the server. Check the address."))
        } catch (e: SocketTimeoutException) {
            throw IOException(Ui.tr("Não deu para falar com o servidor. Confira o endereço.", "Couldn't reach the server. Check the address."))
        } finally {
            c.disconnect()
        }
    }

    private fun parse(body: String?): JSONObject? {
        return try {
            JSONObject(body).optJSONObject("js")
        } catch (e: JSONException) {
            null
        }
    }

    private fun js(body: String?): JSONObject? = parse(body)

    private fun jsArray(body: String?): JSONArray? {
        try {
            val js = JSONObject(body).opt("js")
            if (js is JSONArray) return js
            if (js is JSONObject) return js.optJSONArray("data")
        } catch (ignored: JSONException) {
        }
        return null
    }

    /** A MAC as the portal wants it: six pairs, upper case, colons ("001a79…" works too). Null if it isn't one. */
    @JvmStatic
    fun mac(typed: String?): String? {
        val hex = if (typed == null) "" else typed.replace(NOT_HEX, "").uppercase()
        if (hex.length != 12) return null
        val b = StringBuilder()
        var i = 0
        while (i < 12) {
            b.append(if (i == 0) "" else ":").append(hex, i, i + 2)
            i += 2
        }
        return b.toString()
    }
}
