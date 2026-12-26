package com.acelerador.android

import com.acelerador.android.weigh.DuplicateFinder
import com.acelerador.android.weigh.JunkScanner
import com.acelerador.android.weigh.JunkScanner.Category
import com.acelerador.android.weigh.SafeDelete
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FilesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val day = 24L * 60 * 60 * 1000

    private fun file(path: String, data: ByteArray = ByteArray(10), ageDays: Int = 40) = File(tmp.root, path).apply {
        parentFile!!.mkdirs(); writeBytes(data); setLastModified(System.currentTimeMillis() - ageDays * day)
    }
    private fun paths(s: JunkScanner.Scan, c: Category) =
        s.groups.firstOrNull { it.category == c }?.files.orEmpty().map { it.relativeTo(tmp.root).path }.toSet()

    @Test fun `arquivos pessoais e nomedia nunca sao listados`() {
        listOf("Privado/.nomedia", "DCIM/.thumbnails/.nomedia", "Documents/tese.bak", "Documents/projeto.old", "Documents/temp/contrato.pdf",
            "Documents/logs/diario.txt", "DCIM/foto.jpg", "Android/data/jogo/cache/save.tmp", "Android/media/x.tmp").forEach { file(it) }
        assertTrue(JunkScanner.scan(tmp.root).groups.isEmpty())
    }

    @Test fun `separa por categoria e respeita a idade`() {
        file("DCIM/.thumbnails/1.jpg"); file("Download/a.tmp"); file("Download/novo.tmp", ageDays = 0)
        file("App/x.log"); file("App/novo.log", ageDays = 2); file("App/cache/sub/y.bin")
        file("Download/velho.apk"); file("Download/novo.apk", ageDays = 5)
        val s = JunkScanner.scan(tmp.root)
        assertEquals(setOf("DCIM/.thumbnails/1.jpg"), paths(s, Category.THUMBS))
        assertEquals(setOf("Download/a.tmp"), paths(s, Category.TEMP))
        assertEquals(setOf("App/x.log"), paths(s, Category.LOGS))
        assertEquals(setOf("App/cache/sub/y.bin"), paths(s, Category.CACHE))
        assertEquals(setOf("Download/velho.apk"), paths(s, Category.APK))
    }

    @Test fun `duplicado exige conteudo inteiro igual`() {
        val a = ByteArray(200_000) { (it % 251).toByte() }
        val b = a.clone().also { it[199_999] = 1 } // só o último byte muda
        file("A/1.bin", a); file("B/2.bin", a); file("C/3.bin", b)
        val g = DuplicateFinder.find(tmp.root, minSize = 1000)
        assertEquals(1, g.size)
        assertEquals(setOf("1.bin", "2.bin"), g[0].files.map { it.name }.toSet())
        assertEquals(200_000L, g[0].wasted)
    }

    @Test fun `marcar todas as copias ainda preserva uma`() {
        val data = ByteArray(5000) { 7 }
        val files = listOf(file("A/1.bin", data), file("B/2.bin", data), file("C/3.bin", data))
        val g = DuplicateFinder.find(tmp.root, minSize = 1000)
        val r = SafeDelete.delete(files.associateWith { SafeDelete.stamp(it) }, g)
        assertEquals(2, r.deleted); assertEquals(10_000L, r.bytes)
        assertEquals(1, files.count { it.exists() })
    }

    @Test fun `arquivo alterado depois da busca nao e apagado`() {
        val f = file("Download/a.tmp"); val stamp = SafeDelete.stamp(f)
        f.writeText("conteudo novo e importante")
        val r = SafeDelete.delete(mapOf(f to stamp), emptyList())
        assertEquals(1, r.changed); assertEquals(0, r.deleted); assertTrue(f.exists())
    }

    @Test(expected = InterruptedException::class) fun `busca pode ser cancelada`() {
        file("A/1.bin"); JunkScanner.scan(tmp.root) { throw InterruptedException() }
    }

    @Test fun `apaga e informa os bytes reais`() {
        val f = file("a.tmp", ByteArray(1234))
        assertEquals(1234L, SafeDelete.delete(mapOf(f to SafeDelete.stamp(f)), emptyList()).bytes); assertFalse(f.exists())
    }
}
