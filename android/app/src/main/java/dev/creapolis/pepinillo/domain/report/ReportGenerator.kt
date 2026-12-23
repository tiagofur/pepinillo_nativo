package dev.creapolis.pepinillo.domain.report

import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.core.network.AIReportResponse
import javax.inject.Inject
import javax.inject.Singleton

interface ReportGenerator {
    /** True when the user has the AI plan but has not been asked for permission yet. */
    fun needsConsent(): Boolean

    /** True when [generate] will send statistics to the cloud AI. */
    fun usesCloudAi(): Boolean

    suspend fun generate(payload: ReportPayload): AIReportResponse
}

@Singleton
class ReportGeneratorImpl @Inject constructor(
    private val remoteGenerator: RemoteReportGenerator,
    private val onDeviceGenerator: OnDeviceReportGenerator,
    private val templateGenerator: TemplateReportGenerator,
    private val featureGate: FeatureGate,
    private val aiConsent: AiConsentStore,
) : ReportGenerator {
    override fun needsConsent(): Boolean =
        featureGate.canUseAI() && aiConsent.current() == AiConsent.Undecided

    override fun usesCloudAi(): Boolean =
        featureGate.canUseAI() && aiConsent.current() == AiConsent.Granted

    override suspend fun generate(payload: ReportPayload): AIReportResponse {
        if (usesCloudAi()) {
            val remoteResult = remoteGenerator.generate(payload)
            if (remoteResult != null) return remoteResult
        }

        if (onDeviceGenerator.isAvailable()) {
            val result = onDeviceGenerator.generate(payload)
            if (result != null) return result
        }
        return templateGenerator.generate(payload)
    }
}
