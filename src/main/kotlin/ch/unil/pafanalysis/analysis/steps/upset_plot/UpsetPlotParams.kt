package ch.unil.pafanalysis.analysis.steps.upset_plot

data class UpsetPlotParams(
    val column: String? = null,
    // "group" (default): one set per group, "sample": one set per sample
    val setLevel: String? = null,
    // groups or samples to show, null means all
    val selSets: List<String>? = null,
    // group level only: minimal number of valid values in a group to count the protein as present (default 1)
    val minNrValid: Int? = null,
    val zeroIsInvalid: Boolean? = null,
    val ignoreImputed: Boolean? = null,
    val minIntersectionSize: Int? = null,
    val maxIntersections: Int? = null,
    // "size" (default) or "degree"
    val sortBy: String? = null,
)

enum class UpsetSetLevel(val value: String) {
    GROUP("group"),
    SAMPLE("sample")
}

enum class UpsetSortBy(val value: String) {
    SIZE("size"),
    DEGREE("degree")
}
