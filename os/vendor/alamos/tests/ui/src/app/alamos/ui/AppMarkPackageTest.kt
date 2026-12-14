package app.alamos.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager.ApplicationInfoFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppMarkPackageTest {
    private val packages = InstrumentationRegistry.getInstrumentation().targetContext.packageManager

    @Test
    fun eachMarkNamesASystemAppOfThisDevice() {
        AppMarks.packages.forEach { name ->
            val flags = packages.getApplicationInfo(name, ApplicationInfoFlags.of(0)).flags
            assertTrue(name, flags and ApplicationInfo.FLAG_SYSTEM != 0)
        }
    }
}
