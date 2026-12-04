package ch.unil.pafanalysis.analysis.steps.upset_plot

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.analysis.model.Header
import ch.unil.pafanalysis.analysis.steps.StepException
import ch.unil.pafanalysis.analysis.steps.StepPaths
import ch.unil.pafanalysis.common.DefaultColors
import ch.unil.pafanalysis.common.ImputationTable
import ch.unil.pafanalysis.common.ReadImputationTableData
import ch.unil.pafanalysis.common.ReadTableData
import ch.unil.pafanalysis.common.Table
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service

@Service
class UpsetPlotComputation {

    @Autowired
    private lateinit var stepPaths: StepPaths

    private val readTableData = ReadTableData()

    private data class SetDef(val name: String, val headers: List<Header>, val color: String?)

    fun run(table: Table?, params: UpsetPlotParams, step: AnalysisStep?): UpsetPlotRes {
        val mapping = step?.columnInfo?.columnMapping
        val expDetails = mapping?.experimentDetails
        val field = params.column ?: mapping?.intCol
        val (headers, _) = readTableData.getDoubleMatrix(table, field, expDetails)

        val groupsOrdered = mapping?.groupsOrdered ?: emptyList()
        // same as in the boxplot: the color defined for the group, otherwise the default color of its position
        fun groupColor(group: String?): String? {
            if (group == null) return null
            val definedColor = expDetails?.values?.find { it.group == group && it.color != null }?.color
            if (definedColor != null) return definedColor
            val i = groupsOrdered.indexOf(group)
            return if (i >= 0) DefaultColors.plotColors[i % DefaultColors.plotColors.size] else null
        }

        val allSets: List<Pair<String, SetDef>> = if (params.setLevel == UpsetSetLevel.SAMPLE.value) {
            headers.map { h ->
                val key = h.experiment?.name ?: h.name ?: ""
                val exp = expDetails?.get(key)
                key to SetDef(exp?.name ?: key, listOf(h), groupColor(exp?.group))
            }
        } else {
            val headerGroups = headers.groupBy { expDetails?.get(it.experiment?.name)?.group }
            if (headerGroups.keys.all { it == null }) throw StepException("No groups are defined. Define groups in the analysis parameters or show samples instead.")
            val orderedGroups = groupsOrdered.filter { headerGroups.containsKey(it) } +
                    headerGroups.keys.filterNotNull().filter { !groupsOrdered.contains(it) }
            orderedGroups.map { g -> g to SetDef(g, headerGroups[g]!!, groupColor(g)) }
        }

        val sets = allSets.filter { params.selSets == null || params.selSets.contains(it.first) }.map { it.second }
        if (sets.isEmpty()) throw StepException("Select at least one group or sample.")
        if (sets.size > 20) throw StepException("An UpSet plot with ${sets.size} sets is not readable, please select at most 20.")

        val imputationTable = if (params.ignoreImputed != false && step?.imputationTablePath != null) {
            ReadImputationTableData().getTable(stepPaths.getOutputRoot() + step.imputationTablePath, step.commonResult?.headers)
        } else null

        val nrRows = table?.cols?.firstOrNull()?.size ?: 0
        val minNrValid = if (params.setLevel == UpsetSetLevel.SAMPLE.value) 1 else (params.minNrValid ?: 1)

        // for every set, which proteins are present
        val membership: List<BooleanArray> = sets.map { set ->
            val validCounts = IntArray(nrRows)
            set.headers.forEach { h ->
                val col = table!!.cols!![h.idx]
                val impIdx = imputationTable?.headers?.indexOfFirst { it.idx == h.idx } ?: -1
                for (r in 0 until nrRows) {
                    if (isValid(col[r], params.zeroIsInvalid != false) && !isImputed(imputationTable, impIdx, r)) validCounts[r]++
                }
            }
            BooleanArray(nrRows) { validCounts[it] >= minNrValid }
        }

        // count the exclusive intersections
        val rowsByKey = LinkedHashMap<List<Int>, MutableList<Int>>()
        var inNoSet = 0
        for (r in 0 until nrRows) {
            val key = sets.indices.filter { membership[it][r] }
            if (key.isEmpty()) inNoSet++ else rowsByKey.getOrPut(key) { mutableListOf() }.add(r)
        }

        val sorted = rowsByKey.entries.map { UpsetIntersection(it.key, it.value.size, it.value) }.sortedWith(
            if (params.sortBy == UpsetSortBy.DEGREE.value) compareBy<UpsetIntersection>({ it.sets.size }, { -it.size })
            else compareBy({ -it.size }, { it.sets.size })
        )
        val shown = sorted.filter { it.size >= (params.minIntersectionSize ?: 1) }.take(params.maxIntersections ?: 30)

        return UpsetPlotRes(
            sets = sets.mapIndexed { i, s ->
                val rows = (0 until nrRows).filter { membership[i][it] }
                UpsetSet(s.name, rows.size, s.color, rows)
            },
            intersections = shown,
            nrIntersections = rowsByKey.size,
            nrProteins = nrRows,
            nrProteinsInNoSet = inNoSet
        )
    }

    private fun isValid(value: Any?, zeroIsInvalid: Boolean): Boolean {
        val d = value as? Double ?: return false
        return !d.isNaN() && !(zeroIsInvalid && d == 0.0)
    }

    private fun isImputed(imputationTable: ImputationTable?, impIdx: Int, row: Int): Boolean {
        if (imputationTable == null || impIdx < 0) return false
        return imputationTable.rows?.getOrNull(row)?.getOrNull(impIdx) == true
    }
}
