package io.github.mangi.eta.data.update

/** SemVer 2.0 precedence, with optional lowercase v and one- or two-part legacy cores. */
internal class AppUpdateVersion private constructor(
    private val core: List<String>,
    private val prerelease: List<String>,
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
        return prerelease.size.compareTo(other.prerelease.size)
    }

    companion object {
        fun parse(value: String): AppUpdateVersion? {
            val versionAndMetadata = value.removePrefix("v").split('+', limit = 2)
            val metadata = versionAndMetadata.getOrNull(1)
            // Metadata is checked for validity but never stored or compared. Leading zeros are legal here.
            if (metadata != null && metadata.split('.').any { !it.isIdentifier() }) return null

            val coreAndPrerelease = versionAndMetadata[0].split('-', limit = 2)
            val core = coreAndPrerelease[0].split('.')
            if (core.size !in 1..3 || core.any { !it.isNumber() || it.hasLeadingZero() }) return null

            val prerelease = coreAndPrerelease.getOrNull(1)?.split('.') ?: emptyList()
            if (prerelease.any { !it.isIdentifier() || (it.isNumber() && it.hasLeadingZero()) }) return null

            // Legacy missing minor/patch segments are zero; all suffixes still follow SemVer.
            return AppUpdateVersion(core + List(3 - core.size) { "0" }, prerelease)
        }

        private fun String.isIdentifier(): Boolean = isNotEmpty() && all {
            it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' || it == '-'
        }

        private fun String.isNumber(): Boolean = isNotEmpty() && all { it in '0'..'9' }

        private fun String.hasLeadingZero(): Boolean = length > 1 && first() == '0'

        // Canonical decimal strings can be ordered without an integer size limit.
        private fun compareNumbers(left: String, right: String): Int {
            val lengthOrder = left.length.compareTo(right.length)
            return if (lengthOrder != 0) lengthOrder else left.compareTo(right)
        }
    }
}
