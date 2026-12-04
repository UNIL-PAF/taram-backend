package ch.unil.pafanalysis.analysis.steps.upset_plot

import ch.unil.pafanalysis.analysis.steps.EchartsPlot

data class UpsetPlotRes(
    val sets: List<UpsetSet>? = null,
    // the intersections that are shown, after sorting and filtering
    val intersections: List<UpsetIntersection>? = null,
    val nrIntersections: Int? = null,
    val nrProteins: Int? = null,
    val nrProteinsInNoSet: Int? = null,
    val plot: EchartsPlot? = null,
)

// rows: indices of the proteins (rows of the result table) in this set
data class UpsetSet(val name: String, val size: Int, val color: String? = null, val rows: List<Int>? = null)

// an exclusive intersection: proteins present in exactly these sets (indices into UpsetPlotRes.sets)
data class UpsetIntersection(val sets: List<Int>, val size: Int, val rows: List<Int>? = null)
