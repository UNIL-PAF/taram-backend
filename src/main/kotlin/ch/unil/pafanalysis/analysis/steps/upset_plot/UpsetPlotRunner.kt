package ch.unil.pafanalysis.analysis.steps.upset_plot

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.analysis.model.AnalysisStepType
import ch.unil.pafanalysis.analysis.service.AnalysisStepRepository
import ch.unil.pafanalysis.analysis.steps.CommonRunner
import ch.unil.pafanalysis.analysis.steps.EchartsPlot
import ch.unil.pafanalysis.analysis.steps.StepLifecycleService
import ch.unil.pafanalysis.analysis.steps.StepException
import com.google.gson.Gson
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.layout.element.Div
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service

@Service
class UpsetPlotRunner() : CommonRunner {

    @Autowired
    private lateinit var stepLifecycle: StepLifecycleService

    @Autowired
    private var analysisStepRepository: AnalysisStepRepository? = null

    @Autowired
    private var asyncRunner: AsyncUpsetPlotRunner? = null

    @Autowired
    private var upsetPlotPdf: UpsetPlotPdf? = null

    private val gson = Gson()

    val version = "1.0"

    override var type: AnalysisStepType? = AnalysisStepType.UPSET_PLOT

    override fun getParameters(step: AnalysisStep?): UpsetPlotParams {
        return if (step?.parameters != null) gson.fromJson(step.parameters, UpsetPlotParams().javaClass) else UpsetPlotParams()
    }

    override fun run(oldStepId: Int, step: AnalysisStep?, params: String?): AnalysisStep {
        val newStep = stepLifecycle.runCommonStep(type!!, version, oldStepId, false, step, params)
        asyncRunner?.runAsync(oldStepId, newStep)
        return newStep!!
    }

    override fun createPdf(step: AnalysisStep, pdf: PdfDocument, plotWidth: Float, stepNr: Int): Div? {
        return upsetPlotPdf?.createPdf(step, pdf, plotWidth, stepNr)
    }

    override fun updatePlotOptions(step: AnalysisStep, echartsPlot: EchartsPlot): String {
        val newResults = gson.fromJson(step.results, UpsetPlotRes().javaClass).copy(plot = echartsPlot)
        analysisStepRepository?.saveAndFlush(step.copy(results = gson.toJson(newResults)))
        return echartsPlot.echartsHash.toString()
    }

    override fun getResult(step: AnalysisStep?): String? {
        val res = gson.fromJson(step?.results, UpsetPlotRes().javaClass)
        return gson.toJson(res.copy(plot = null))
    }

    /** Rows of the proteins in the intersection or set with the given index (as in the results). */
    fun getSelectedRows(step: AnalysisStep?, intersectionIdx: Int?, setIdx: Int?): Set<Int> {
        if (step?.type != type?.value) throw StepException("Step [${step?.id}] is not an UpSet plot.")
        val res = gson.fromJson(step?.results, UpsetPlotRes().javaClass)
        val rows = if (intersectionIdx != null) res.intersections?.getOrNull(intersectionIdx)?.rows
            else res.sets?.getOrNull(setIdx ?: -1)?.rows
        return rows?.toSet() ?: throw StepException("No proteins found, please re-run the UpSet plot.")
    }

    override fun getCopyDifference(step: AnalysisStep, origStep: AnalysisStep?): String? {
        val params = getParameters(step)
        val orig = getParameters(origStep)
        val message = (if (params.column != orig.column) " [Column: ${params.column}]" else "")
            .plus(if (params.setLevel != orig.setLevel) " [Sets: ${params.setLevel}]" else "")
            .plus(if (params.selSets != orig.selSets) " [Selected: ${params.selSets?.joinToString(", ") ?: "all"}]" else "")
            .plus(if (params.minNrValid != orig.minNrValid) " [Min. valid values: ${params.minNrValid}]" else "")
            .plus(if (params.zeroIsInvalid != orig.zeroIsInvalid) " [0 is missing: ${params.zeroIsInvalid}]" else "")
            .plus(if (params.ignoreImputed != orig.ignoreImputed) " [Ignore imputed: ${params.ignoreImputed}]" else "")
            .plus(if (params.minIntersectionSize != orig.minIntersectionSize) " [Min. intersection size: ${params.minIntersectionSize}]" else "")
            .plus(if (params.maxIntersections != orig.maxIntersections) " [Max. intersections: ${params.maxIntersections}]" else "")
            .plus(if (params.sortBy != orig.sortBy) " [Sort by: ${params.sortBy}]" else "")
        return if (message != "") "Parameter(s) changed:".plus(message) else null
    }
}
