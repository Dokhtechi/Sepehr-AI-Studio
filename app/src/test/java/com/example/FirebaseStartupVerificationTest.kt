package com.example

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.auth.GoogleAuthManager
import com.example.data.firebase.configureAppCheck
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FirebaseStartupVerificationTest {

    @Test
    fun googleServicesResourcesAreGeneratedAndValid() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val googleAppIdRes = context.resources.getIdentifier("google_app_id", "string", context.packageName)
        val projectIdRes = context.resources.getIdentifier("project_id", "string", context.packageName)
        val webClientIdRes = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        val apiKeyRes = context.resources.getIdentifier("google_api_key", "string", context.packageName)

        assertTrue("Expected string/google_app_id resource to be generated from app/google-services.json", googleAppIdRes != 0)
        assertTrue("Expected string/project_id resource to be generated from app/google-services.json", projectIdRes != 0)
        assertTrue("Expected string/default_web_client_id resource to be generated from app/google-services.json", webClientIdRes != 0)
        assertTrue("Expected string/google_api_key resource to be generated from app/google-services.json", apiKeyRes != 0)

        val googleAppId = context.getString(googleAppIdRes)
        val projectId = context.getString(projectIdRes)
        val webClientId = context.getString(webClientIdRes)
        val apiKey = context.getString(apiKeyRes)

        assertTrue("google_app_id must be non-blank", googleAppId.startsWith("1:"))
        assertEquals("gen-lang-client-0767520057", projectId)
        assertTrue("default_web_client_id must be non-blank", webClientId.isNotBlank())
        assertTrue("google_api_key must be non-blank", apiKey.isNotBlank())

        val options = FirebaseOptions.fromResource(context)
        assertNotNull("FirebaseOptions.fromResource(context) must not be null", options)
        assertEquals("gen-lang-client-0767520057", options!!.projectId)
        assertEquals(googleAppId, options.applicationId)
    }

    @Test
    fun firebaseInitProviderIsActiveInMergedManifestSingleProcess() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PROVIDERS
        )
        val providers = pkgInfo.providers.orEmpty()
        val firebaseProvider = providers.firstOrNull {
            it.name == "com.google.firebase.provider.FirebaseInitProvider"
        }

        assertNotNull("FirebaseInitProvider must be present in merged AndroidManifest.xml", firebaseProvider)
        assertEquals(
            "${context.packageName}.firebaseinitprovider",
            firebaseProvider!!.authority
        )
        assertEquals(
            "App must run in single default process so FirebaseInitProvider initializes the process",
            context.packageName,
            firebaseProvider.processName
        )
    }

    @Test
    fun firebaseAppInitializesBeforeGoogleAuthManagerWithoutDuplicates() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        if (FirebaseApp.getApps(context).isEmpty()) {
            val initialized = FirebaseApp.initializeApp(context)
            assertNotNull("FirebaseApp.initializeApp(context) must succeed using generated resources", initialized)
        }

        val countBefore = FirebaseApp.getApps(context).size
        assertEquals("Exactly one default FirebaseApp instance should be initialized", 1, countBefore)

        // Calling configureAppCheck must not trigger duplicate FirebaseApp initialization
        configureAppCheck(context, null)
        assertEquals("FirebaseApp must not be initialized twice", 1, FirebaseApp.getApps(context).size)

        // Accessing GoogleAuthManager.currentUser (GoogleAuthManager.kt:54 & 60 / MainActivity.kt:114)
        // must succeed without throwing IllegalStateException: Default FirebaseApp is not initialized.
        val authManager = GoogleAuthManager(context)
        val currentUser = authManager.currentUser
        // In an unauthenticated Robolectric test environment currentUser is null (no crash).
        assertEquals(null, currentUser)
    }
}
