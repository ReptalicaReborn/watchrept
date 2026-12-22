package com.dihcord.app.ui

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.ErrorResult
import coil.request.SuccessResult
import com.dihcord.app.DihcordTheme
import com.dihcord.app.Perf
import com.dihcord.app.SetupPreferences
import com.dihcord.app.api.Attachment
import com.dihcord.app.api.DiscordMessage
import com.dihcord.app.api.Embed
import com.dihcord.app.screens.MessageBubble
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/** Which copy of a picture the chat downloads: always the original, except in lite mode. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w216dp-h216dp-round-watch-xhdpi")
class ChatPictureTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val photo = "https://media.discordapp.net/attachments/1/2/photo.jpg?ex=aa"
    private val site = "https://example.com/big.jpg"
    private val siteProxy = "https://images-ext-1.discordapp.net/external/sig/https/example.com/big.jpg"

    private val downloads = CopyOnWriteArrayList<String>()
    private var refused: (String) -> Boolean = { false }

    private fun lite(on: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        SetupPreferences.setPerfMode(app, if (on) Perf.Mode.ON else Perf.Mode.OFF)
        Perf.init(app)
    }

    /** Draws a message with a 4000x3000 photo, or a link whose preview has a 2400x1200 picture. */
    private fun show(link: Boolean = false) {
        val loader = ImageLoader.Builder(rule.activity).components {
            add(Interceptor { chain ->
                val url = chain.request.data.toString()
                downloads += url
                if (refused(url)) ErrorResult(null, chain.request, IOException("refused"))
                else SuccessResult(ColorDrawable(Color.RED), chain.request, DataSource.NETWORK)
            })
        }.build()
        val msg = DiscordMessage(
            "1", "2", SampleData.mira, "", "2026-01-01T00:00:00+00:00", null,
            attachments = if (link) emptyList() else listOf(Attachment("1", "photo.jpg", photo, photo, "image/jpeg", 4000, 3000)),
            embeds = if (!link) emptyList() else listOf(
                Embed("article", "News", null, null, null, null, site, null, null, null, null, null,
                    displayImageProxyUrl = siteProxy, displayImageWidth = 2400, displayImageHeight = 1200)
            ),
        )
        rule.setContent { DihcordTheme { MessageBubble(msg = msg, isContinuation = true, imageLoader = loader, onReact = {}, onLongPress = {}) } }
        rule.waitForIdle()
    }

    @Test
    fun `originals are downloaded when lite mode is off`() {
        lite(false)
        show()
        assertEquals(listOf(photo), downloads)
        rule.onNodeWithContentDescription("photo.jpg").performClick()
        rule.waitForIdle()
        assertEquals("full screen", listOf(photo, photo), downloads)
    }

    @Test
    fun `lite mode downloads a copy the size it is drawn at, and a bigger one full screen`() {
        lite(true)
        show()
        assertEquals(listOf("$photo&format=webp&width=240&height=180"), downloads)
        rule.onNodeWithContentDescription("photo.jpg").performClick()
        rule.waitForIdle()
        assertEquals("full screen", "$photo&format=webp&width=960&height=720", downloads.last())
    }

    @Test
    fun `lite mode falls back to the original when there is no copy`() {
        lite(true)
        refused = { "format=webp" in it }
        show()
        assertEquals(listOf("$photo&format=webp&width=240&height=180", photo), downloads)
    }

    @Test
    fun `full screen keeps the small copy when the bigger one can't be loaded`() {
        lite(true)
        refused = { "width=960" in it }
        show()
        rule.onNodeWithContentDescription("photo.jpg").performClick()
        rule.waitForIdle()
        val small = "$photo&format=webp&width=240&height=180"
        assertEquals(listOf(small, "$photo&format=webp&width=960&height=720", small), downloads)
    }

    @Test
    fun `link previews are the site's own picture when lite mode is off`() {
        lite(false)
        show(link = true)
        assertEquals(listOf(site), downloads)
    }

    @Test
    fun `link previews are Discord's small copy in lite mode`() {
        lite(true)
        show(link = true)
        assertEquals(listOf("$siteProxy?format=webp&width=320&height=160"), downloads)
    }
}
