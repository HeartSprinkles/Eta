package io.github.mangi.eta.agent.privacy

import io.github.mangi.eta.agent.model.provider.ProviderRequestPurpose

/** 把 Provider 侧用途映射为本模块的稳定用途枚举。 */
internal fun ProviderRequestPurpose.toPrivacyMaskingPurpose(): PrivacyMaskingPurpose = when (this) {
    ProviderRequestPurpose.CHAT -> PrivacyMaskingPurpose.CHAT
    ProviderRequestPurpose.COMPACTION -> PrivacyMaskingPurpose.CONTEXT_COMPACTION
    ProviderRequestPurpose.TITLE_GENERATION -> PrivacyMaskingPurpose.TITLE_GENERATION
    ProviderRequestPurpose.TRANSCRIPT_REFINE -> PrivacyMaskingPurpose.ASR_REFINEMENT
    ProviderRequestPurpose.REPLY_REWRITE -> PrivacyMaskingPurpose.OTHER_TEXT_REQUEST
}
