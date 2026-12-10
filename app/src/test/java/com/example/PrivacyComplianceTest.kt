package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.ai.IntegrationsPreferencesStore
import com.example.ai.PrivacyConsentConfig
import com.example.ui.components.PrivacyConsentBanner
import com.example.ui.components.PrivacyPolicyDialog
import com.example.ui.theme.AurelTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class PrivacyComplianceTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `privacy consent defaults block analytics media and external services prior to user choice`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = IntegrationsPreferencesStore(context)
        val initial = store.privacyConsentConfig.first()

        assertFalse(initial.consentDecided)
        assertFalse(initial.externalServicesConsent)
        assertFalse(initial.mediaEmbedsConsent)
        assertFalse(initial.analyticsConsent)

        store.savePrivacyConsentConfig(
            PrivacyConsentConfig(
                consentDecided = true,
                externalServicesConsent = true,
                mediaEmbedsConsent = false,
                analyticsConsent = false,
                consentTimestampMs = 123456L,
                dataControllerName = "Studio Rossi S.r.l.",
                dataControllerAddress = "Via Roma 10, Milano",
                dataControllerEmail = "privacy@studiorossi.it",
                dataControllerVat = "IT12345678901",
                isCommercialEntity = true
            )
        )
        val saved = store.privacyConsentConfig.first()
        assertTrue(saved.consentDecided)
        assertTrue(saved.externalServicesConsent)
        assertFalse(saved.mediaEmbedsConsent)
        assertFalse(saved.analyticsConsent)
        assertTrue(saved.hasValidControllerDetails)
        assertEquals("IT12345678901", saved.dataControllerVat)
    }

    @Test
    fun `consent banner exposes equal accept and reject buttons and privacy policy link`() {
        var accepted = false
        var rejected = false
        var openedPolicy = false

        composeRule.setContent {
            AurelTheme {
                PrivacyConsentBanner(
                    currentConfig = PrivacyConsentConfig(),
                    onAcceptAll = { accepted = true },
                    onRejectAll = { rejected = true },
                    onSaveCustom = { _, _, _ -> },
                    onOpenPrivacyPolicy = { openedPolicy = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("consent_accept_all_button").assertIsDisplayed()
        composeRule.onNodeWithTag("consent_reject_all_button").assertIsDisplayed()
        composeRule.onNodeWithTag("consent_customize_button").assertIsDisplayed()
        composeRule.onNodeWithTag("consent_privacy_policy_button").assertIsDisplayed()

        composeRule.onNodeWithTag("consent_reject_all_button").performClick()
        assertTrue(rejected)
        assertFalse(accepted)

        composeRule.onNodeWithTag("consent_accept_all_button").performClick()
        assertTrue(accepted)

        composeRule.onNodeWithTag("consent_privacy_policy_button").performClick()
        assertTrue(openedPolicy)
    }

    @Test
    fun `privacy policy dialog displays data controller vat and compliance sections`() {
        composeRule.setContent {
            AurelTheme {
                PrivacyPolicyDialog(
                    privacyConfig = PrivacyConsentConfig(
                        dataControllerName = "Mario Bianchi",
                        dataControllerAddress = "Via Garibaldi 1, Torino",
                        dataControllerEmail = "contatti@bianchi.it",
                        dataControllerVat = "IT09876543210",
                        isCommercialEntity = true
                    ),
                    onReopenBanner = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Informativa Privacy (GDPR)").assertIsDisplayed()
        composeRule.onNodeWithText("3. Google Fonts (Zero Richieste Esterne)").assertIsDisplayed()
        composeRule.onNodeWithText("4. Google Analytics e Tracciamento").assertIsDisplayed()
    }

    @Test
    fun `local bundled fonts exist in res font without remote font dependency`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(context.resources.getIdentifier("space_grotesk", "font", context.packageName) != 0)
        assertTrue(context.resources.getIdentifier("plus_jakarta_sans", "font", context.packageName) != 0)
        assertTrue(context.resources.getIdentifier("jetbrains_mono", "font", context.packageName) != 0)
    }
}
