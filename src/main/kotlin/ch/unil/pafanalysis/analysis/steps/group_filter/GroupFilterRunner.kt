package ch.unil.pafanalysis.analysis.steps.group_filter

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.analysis.model.AnalysisStepType
import ch.unil.pafanalysis.analysis.steps.CommonRunner
import com.itextpdf.kernel.geom.PageSize
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.layout.Document
import com.itextpdf.layout.element.Div
import com.itextpdf.layout.element.Paragraph
import com.itextpdf.layout.element.Text
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import ch.unil.pafanalysis.analysis.steps.StepLifecycleService
import com.google.gson.Gson

@Service
class GroupFilterRunner() : CommonRunner {

    @Autowired
    private lateinit var stepLifecycle: StepLifecycleService

    private val gson = Gson()

    val version = "1.0"

    @Autowired
    var asyncGroupFilterRunner: AsyncGroupFilterRunner? = null

    @Autowired
    var groupFilterPdf: GroupFilterPdf? = null

    override var type: AnalysisStepType? = AnalysisStepType.GROUP_FILTER

    override fun getParameters(step: AnalysisStep?): GroupFilterParams {
        return if(step?.parameters != null) gson.fromJson(step?.parameters, GroupFilterParams().javaClass) else GroupFilterParams()
    }

    override fun createPdf(step: AnalysisStep, pdf: PdfDocument, pageWidth: Float, stepNr: Int): Div? {
        return groupFilterPdf?.createPdf(step, pdf, pageWidth, stepNr)
    }

    override fun run(oldStepId: Int, step: AnalysisStep?, params: String?): AnalysisStep {
        val newStep = stepLifecycle.runCommonStep(type!!, version, oldStepId, true, step, params)
            asyncGroupFilterRunner?.runAsync(oldStepId, newStep)
        return newStep!!
    }

    override fun getCopyDifference(step: AnalysisStep, origStep: AnalysisStep?): String? {
        val params = gson.fromJson(step.parameters, GroupFilterParams::class.java)
        val origParams = if (origStep?.parameters != null) gson.fromJson(
            origStep.parameters,
            GroupFilterParams::class.java
        ) else null

        val filterInGroupText = when(params.filterInGroup ) {
            FilterInGroup.ONE_GROUP.value -> FilterInGroup.ONE_GROUP.text
            FilterInGroup.ALL_GROUPS.value -> FilterInGroup.ALL_GROUPS.text
            else -> "NONE"
        }

        return "Parameter(s) changed:"
            .plus(if (params.minNrValid != origParams?.minNrValid) " [Minimal number of valid: ${params.minNrValid}]" else "")
            .plus(if (params.filterInGroup != origParams?.filterInGroup) " [Number of valid entries required in: ${filterInGroupText}]" else "")
            .plus(if ((params.excludedGroups ?: emptyList()) != (origParams?.excludedGroups ?: emptyList<String>())) " [Excluded groups: ${params.excludedGroups?.joinToString(", ") ?: "none"}]" else "")
    }

}