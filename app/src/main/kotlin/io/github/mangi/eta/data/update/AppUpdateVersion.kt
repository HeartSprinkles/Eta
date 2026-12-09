package io.github.mangi.eta.data.update

/** SemVer 2.0 precedence, with optional lowercase v and one- or two-part legacy cores. */
internal class AppUpdateVersion private constructor(
    private val core: List<String>,
    private val prerelease: List<String>,
    private val modRevision: Int?,
) : Comparable<AppUpdateVersion> {
    override fun compareTo(other: AppUpdateVersion): Int {
        for (index in core.indices) {
            val order = compareNumbers(core[index], other.core[index])
            if (order != 0) return order
        }

        // At the same core version, every prerelease (including -debug) precedes the normal version.
        if (prerelease.isEmpty() != other.prerelease.isEmpty()) {
            return if (prerelease.isEmpty()) 1 else -1
        }
        for (index in 0 until minOf(prerelease.size, other.prerelease.size)) {
            val left = prerelease[index]
            val right = other.prerelease[index]
            val leftIsNumber = left.isNumber()
            val rightIsNumber = right.isNumber()
            val order = when {
                leftIsNumber && rightIsNumber -> compareNumbers(left, right)
                leftIsNumber -> -1
                rightIsNumber -> 1
                else -> left.compareTo(right) // Identifiers are ASCII only.
            }
            if (order != 0) return order
        }
        if (prerelease.size != other.prerelease.size) return prerelease.size.compareTo(other.prerelease.size)
        // 核心与预发布优先级相同：仅当双方都携带合法 +mod.<revision> 时按序号排序，否则按 SemVer 忽略构建元数据。
        val left = modRevision
        val right = other.modRevision
        return if (left != null && right != null) left.compareTo(right) else 0
    }

    companion object {
        fun parse(value: String): AppUpdateVersion? {
            val versionAndMetadata = value.removePrefix("v").split('+', limit = 2)
            val metadata = versionAndMetadata.getOrNull(1)
            // Metadata is checked for validity; leading zeros are legal in ordinary metadata.
            if (metadata != null && metadata.split('.').any { !it.isIdentifier() }) return null
            val modRevision = metadata?.let(::parseModRevision)

            val coreAndPrerelease = versionAndMetadata[0].split('-', limit = 2)
            val core = coreAndPrerelease[0].split('.')
            if (core.size !in 1..3 || core.any { !it.isNumber() || it.hasLeadingZero() }) return null

            val prerelease = coreAndPrerelease.getOrNull(1)?.split('.') ?: emptyList()
            if (prerelease.any { !it.isIdentifier() || (it.isNumber() && it.hasLeadingZero()) }) return null

            // Legacy missing minor/patch segments are zero; all suffixes still follow SemVer.
            return AppUpdateVersion(core + List(3 - core.size) { "0" }, prerelease, modRevision)
        }

        private fun String.isIdentifier(): Boolean = isNotEmpty() && all {
            it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' || it == '-'
        }

        private fun String.isNumber(): Boolean = isNotEmpty() && all { it in '0'..'9' }

        // 仅识别唯一的 "mod.<digits>" 构建元数据标识；非规范或缺失时返回 null，按普通元数据忽略。
        private fun parseModRevision(metadata: String): Int? {
            val parts = metadata.split('.')
            if (parts.size != 2 || parts[0] != "mod") return null
            val digits = parts[1]
            if (!digits.isNumber() || digits.hasLeadingZero()) return null
            return digits.toIntOrNull()
        }

        private fun String.hasLeadingZero(): Boolean = length > 1 && first() == '0'

        // Canonical decimal strings can be ordered without an integer size limit.
        private fun compareNumbers(left: String, right: String): Int {
            val lengthOrder = left.length.compareTo(right.length)
            return if (lengthOrder != 0) lengthOrder else left.compareTo(right)
        }
    }
}
