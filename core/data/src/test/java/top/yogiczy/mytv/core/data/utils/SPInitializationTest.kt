package top.yogiczy.mytv.core.data.utils

import org.junit.Assert.assertThrows
import org.junit.Test

class SPInitializationTest {

    @Test
    fun `reading before initialization fails instead of returning a default`() {
        assertThrows(IllegalStateException::class.java) {
            SP.getString("APP_STARTUP_SCREEN", "Dashboard")
        }
    }
}
