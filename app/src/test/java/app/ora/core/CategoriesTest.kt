package app.ora.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CategoriesTest {

    @Test
    fun `user choice beats everything`() {
        assertEquals(Category.LEARNING, Categories.resolve("com.google.android.youtube", declared = 2, override = Category.LEARNING))
    }

    @Test
    fun `well known apps get a sensible default`() {
        assertEquals(Category.SOCIAL, Categories.resolve("com.instagram.android", declared = null, override = null))
        assertEquals(Category.VIDEO, Categories.resolve("com.google.android.youtube", declared = null, override = null))
        assertEquals(Category.COMMUNICATION, Categories.resolve("com.whatsapp", declared = 4, override = null))
    }

    @Test
    fun `falls back to the category the app declares`() {
        assertEquals(Category.GAMES, Categories.resolve("com.some.game", declared = 0, override = null))
        assertEquals(Category.WORK, Categories.resolve("com.some.notes", declared = 7, override = null))
    }

    @Test
    fun `unknown apps are other`() {
        assertEquals(Category.OTHER, Categories.resolve("com.unknown", declared = -1, override = null))
    }
}
