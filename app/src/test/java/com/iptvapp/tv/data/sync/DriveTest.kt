package com.iptvapp.tv.data.sync

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Finto Google in memoria: risponde alle stesse chiamate che fa l'app. */
private class FakeGoogle : Interceptor {
    class F(val id: String, val name: String, val folder: Boolean, val props: String, val parent: String?, var data: ByteArray, val created: Int, var modified: Int)
    val files = mutableListOf<F>()
    var clock = 0
    var valid = "t1"
    val pending = ArrayDeque<String>()
    /** Eseguito una volta sola prima della prossima creazione: simula un'altra TV che arriva nello stesso istante. */
    var beforeCreate: (() -> Unit)? = null

    val http = OkHttpClient.Builder().addInterceptor(this).build()
    private fun time(n: Int) = "2026-12-28T10:%02d:%02d.000Z".format(n / 60, n % 60)

    override fun intercept(chain: Interceptor.Chain): Response {
        val r = chain.request()
        val (code, body) = answer(r)
        return Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(code).message("x").body(body.toResponseBody("application/json".toMediaType())).build()
    }

    private fun bytes(r: Request) = Buffer().also { r.body!!.writeTo(it) }.readByteArray()

    private fun answer(r: Request): Pair<Int, ByteArray> {
        val path = r.url.encodedPath
        if (path == "/device/code") return 200 to """{"device_code":"d","user_code":"ABCD-EFGH","verification_url":"https://www.google.com/device","expires_in":1800,"interval":1}""".toByteArray()
        if (path == "/token") {
            val f = r.body as FormBody
            val form = (0 until f.size).associate { f.name(it) to f.value(it) }
            val s = pending.removeFirstOrNull() ?: """{"access_token":"$valid","expires_in":3600}"""
            check(form["client_id"] == "id" && form["client_secret"] == "segreto")
            return (if ("error" in s) 400 else 200) to s.toByteArray()
        }
        if (r.header("Authorization") != "Bearer $valid") return 401 to "{}".toByteArray()
        val id = path.substringAfter("/files", "").removePrefix("/")
        val f = files.firstOrNull { it.id == id }
        return when {
            r.method == "GET" && id.isEmpty() -> {
                val q = r.url.queryParameter("q")!!
                val l = files.filter {
                    when {
                        "mimeType" in q -> it.folder
                        else -> it.parent == q.substringAfter("'").substringBefore("'")
                    }
                }
                200 to """{"files":[${l.joinToString(",") { """{"id":"${it.id}","name":"${it.name}","createdTime":"${time(it.created)}","modifiedTime":"${time(it.modified)}","appProperties":${it.props}}""" }}]}""".toByteArray()
            }
            r.method == "POST" -> {
                beforeCreate?.let { beforeCreate = null; it() }
                val m = r.body as? MultipartBody
                val meta = Json.parseToJsonElement((if (m != null) Buffer().also { m.part(0).body.writeTo(it) }.readByteArray() else bytes(r)).decodeToString()).jsonObject
                val parent = meta["parents"]?.jsonArray?.first()?.jsonPrimitive?.content
                clock++
                files += F("f$clock", meta["name"]!!.jsonPrimitive.content, m == null, meta["appProperties"]?.toString() ?: "{}", parent,
                    m?.let { Buffer().also { b -> it.part(1).body.writeTo(b) }.readByteArray() } ?: ByteArray(0), clock, clock)
                200 to """{"id":"f$clock"}""".toByteArray()
            }
            f == null -> 404 to "{}".toByteArray()
            r.method == "GET" -> 200 to f.data
            r.method == "PATCH" -> { f.data = bytes(r); f.modified = ++clock; 200 to """{"id":"$id"}""".toByteArray() }
            else -> { files.remove(f); 204 to ByteArray(0) }
        }
    }
}

class DriveTest {
    private fun store(g: FakeGoogle) = DriveStore(g.http) { g.valid }

    @Test fun dueTvSiLeggonoELaChiaveEComune() = runBlocking {
        val g = FakeGoogle()
        val a = store(g); val b = store(g)
        a.use { write("secure-a.json", Json.encodeToString(Sealed.serializer(), seal("ciao".toByteArray())).toByteArray()) }
        b.use {
            assertEquals(listOf("secure-a.json"), list())
            assertArrayEquals("ciao".toByteArray(), open(Json.decodeFromString(Sealed.serializer(), read("secure-a.json")!!.decodeToString())))
            assertTrue(modified("secure-a.json") > 0)
        }
        assertFalse("ciao" in g.files.first { it.name == "secure-a.json" }.data.decodeToString())
        assertEquals(1, g.files.count { it.folder }); assertEquals(2, g.files.size)
    }

    @Test fun riscriveSenzaDoppioniECancella() = runBlocking {
        val g = FakeGoogle()
        val s = store(g)
        s.use { write("x", byteArrayOf(1)); write("x", byteArrayOf(2)) }
        s.use { write("x", byteArrayOf(3)); assertArrayEquals(byteArrayOf(3), read("x")) }
        assertEquals(1, g.files.count { it.name == "x" })
        s.use { delete("x"); assertNull(read("x")); assertEquals(emptyList<String>(), list()) }
    }

    @Test fun primoCollegamentoDiDueTvNelloStessoMomento() = runBlocking {
        val g = FakeGoogle()
        val a = store(g); val b = store(g)
        lateinit var fromB: Sealed
        g.beforeCreate = { runBlocking { b.use { fromB = seal("B".toByteArray()); write("b", byteArrayOf(9)) } } }
        a.use {
            assertEquals(listOf("b"), list()) // ha scelto la cartella dell'altra TV, la più vecchia
            assertArrayEquals("B".toByteArray(), open(fromB))
        }
    }

    @Test fun cartellaCancellataSiRicrea() = runBlocking {
        val g = FakeGoogle()
        val s = store(g)
        s.use { write("x", byteArrayOf(1)) }
        g.files.clear()
        store(g).use { assertEquals(emptyList<String>(), list()); write("x", byteArrayOf(2)) }
        assertEquals(1, g.files.count { it.name == "x" })
    }

    @Test fun accessoConCodiceTokenScadutoERevocato() = runBlocking {
        val g = FakeGoogle()
        val auth = GoogleAuth(g.http, "id", "segreto")
        val scopes = GoogleAuth.SCOPE
        g.pending += listOf("""{"error":"authorization_pending"}""", """{"access_token":"t1","refresh_token":"r","expires_in":3600,"scope":"$scopes"}""")
        val c = auth.start()
        assertEquals("ABCD-EFGH", c.userCode)
        assertEquals("r", auth.await(c))
        val s = DriveStore(g.http) { auth.accessToken("r", it) }
        s.use { write("x", byteArrayOf(1)) }
        g.valid = "t2" // il primo token smette di valere: se ne chiede un altro da soli
        s.use { assertArrayEquals(byteArrayOf(1), read("x")) }
        g.valid = "t3"
        g.pending += """{"error":"invalid_grant"}"""
        assertTrue(runCatching { s.use { list() } }.exceptionOrNull() is DriveAccessLost)
    }

    @Test fun permessiTolti() = runBlocking {
        val g = FakeGoogle()
        val auth = GoogleAuth(g.http, "id", "segreto")
        g.pending += """{"access_token":"t1","refresh_token":"r","expires_in":3600,"scope":"openid"}"""
        assertTrue(runCatching { auth.await(auth.start()) }.exceptionOrNull()!!.message!!.startsWith("Manca il permesso"))
    }
}
