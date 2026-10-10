package com.github.mytv.android

import android.content.Intent
import org.junit.Assert.assertTrue
import org.junit.Test

class SharJeckVoiceIntentPolicyTest {
    @Test
    fun voiceIntentReusesPlayerInsteadOfRecreatingIt() {
        val flags = SharJeckOpenUtils.VOICE_KEYWORD_INTENT_FLAGS
        assertTrue(flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
        assertTrue(flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
        assertTrue(flags and Intent.FLAG_ACTIVITY_REORDER_TO_FRONT != 0)
    }
}
