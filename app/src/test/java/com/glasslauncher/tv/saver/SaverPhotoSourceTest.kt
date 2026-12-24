package com.glasslauncher.tv.saver

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SaverPhotoSourceTest {
    @Test fun bingGivesEachPhotoOnce() {
        fun day(mkt: String) = JSONObject("""{"images":[{"urlbase":"/th?id=OHR.Fuji_$mkt","copyright":"Mount Fuji, Japan (© A B/Getty)","title":"T"}]}""")
        assertEquals(listOf(SaverPhoto("https://www.bing.com/th?id=OHR.Fuji_EN-US1_UHD.jpg", "Mount Fuji, Japan", "© A B/Getty")), SaverPhotoSource.bing(listOf(day("EN-US1"), day("DE-DE2"), JSONObject())))
    }

    @Test fun onlyWideLargePaintings() {
        fun p(w: Int, h: Int) = """{"title":"P","creation_date":"1859","creators":[{"description":"R. Duncanson (American, 1821)"}],"images":{"print":{"width":"$w","height":"$h","url":"https://x/$w.jpg"}}}"""
        val l = SaverPhotoSource.paintings(listOf(JSONObject("""{"data":[${p(3400, 2000)},${p(3400, 3300)},${p(1200, 600)},{"title":"none"}]}""")))
        assertEquals(listOf(SaverPhoto("https://x/3400.jpg", "P", "R. Duncanson, 1859 · Cleveland Museum of Art")), l)
    }

    @Test fun uprightAndSquareAreShownWhole() {
        assertEquals(listOf(true, true, false), listOf(1080 to 1920, 1000 to 1000, 4000 to 3000).map { SaverPhotoSource.showsWhole(it.first, it.second) })
    }
}
