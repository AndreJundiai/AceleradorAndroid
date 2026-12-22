package com.acelerador.android

import com.acelerador.android.JunkScanner.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class JunkScannerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val day = 24L * 60 * 60 * 1000

    private fun file(path: String, size: Int = 10, ageDays: Int = 30) = File(tmp.root, path).apply {
        parentFile!!.mkdirs()
        writeBytes(ByteArray(size))
        setLastModified(System.currentTimeMillis() - ageDays * day)
    }

    private fun paths(s: JunkScanner.Scan, c: Category) =
        s.groups.firstOrNull { it.category == c }?.files.orEmpty().map { it.relativeTo(tmp.root).path }.toSet()

    @Test fun `arquivos pessoais e nomedia nunca entram`() {
        val keep = listOf(
            file("Privado/.nomedia", 0), file("DCIM/.thumbnails/.nomedia", 0), file("Documents/vazio.txt", 0),
            file("Documents/tese.bak"), file("Documents/projeto.old"), file("Documents/temp/contrato.pdf"),
            file("Documents/logs/diario.txt"), file("DCIM/Camera/foto.jpg"),
            file("Android/data/jogo/cache/save.tmp"), file("Android/media/com.whatsapp/x.tmp"),
        )
        val scan = JunkScanner.scan(tmp.root)
        JunkScanner.delete(scan.groups.flatMap { it.files })
        keep.forEach { assertTrue("apagou ${it.path}", it.exists()) }
    }

    @Test fun `separa por categoria e respeita a idade`() {
        file("DCIM/.thumbnails/1.jpg"); file("Download/a.tmp"); file("Download/novo.tmp", ageDays = 0)
        file("App/x.log"); file("App/novo.log", ageDays = 2); file("App/cache/sub/y.bin"); file("Download/app.apk")
        File(tmp.root, "App/vazia").mkdirs(); File(tmp.root, "Music").mkdirs()
        val s = JunkScanner.scan(tmp.root)
        assertEquals(setOf("DCIM/.thumbnails/1.jpg"), paths(s, Category.THUMBS))
        assertEquals(setOf("Download/a.tmp"), paths(s, Category.TEMP))
        assertEquals(setOf("App/x.log"), paths(s, Category.LOGS))
        assertEquals(setOf("App/cache/sub/y.bin"), paths(s, Category.CACHE))
        assertEquals(setOf("Download/app.apk"), paths(s, Category.APK))
        assertEquals(setOf("App/vazia"), paths(s, Category.EMPTY))
    }

    @Test fun `arquivos grandes em ordem e sem repetir categorias`() {
        file("Movies/m.mp4", 300); file("Movies/g.mp4", 500); file("Download/z.apk", 900); file("Movies/p.mp4", 10)
        assertEquals(listOf("g.mp4", "m.mp4"), JunkScanner.scan(tmp.root, bigLimit = 200).bigFiles.map { it.name })
    }

    @Test fun `pasta que ganhou conteudo depois da busca nao e apagada`() {
        val dir = File(tmp.root, "App/vazia").apply { mkdirs() }
        val s = JunkScanner.scan(tmp.root)
        val novo = file("App/vazia/importante.txt")
        assertEquals(1, JunkScanner.delete(s.groups.flatMap { it.files }).failed)
        assertTrue(novo.exists() && dir.exists())
    }

    @Test fun `informa o espaco liberado`() {
        val f = file("Download/a.tmp", 1234)
        val r = JunkScanner.delete(JunkScanner.scan(tmp.root).groups.flatMap { it.files })
        assertEquals(1234L, r.bytes); assertEquals(1, r.count); assertFalse(f.exists())
    }
}
