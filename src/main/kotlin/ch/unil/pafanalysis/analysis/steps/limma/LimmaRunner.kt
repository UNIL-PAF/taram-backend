package ch.unil.pafanalysis.analysis.steps.limma

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.analysis.model.AnalysisStepType
import ch.unil.pafanalysis.analysis.steps.CommonRunner
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.layout.element.Div
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import ch.unil.pafanalysis.analysis.steps.StepLifecycleService
import com.google.gson.Gson

/*
    @Deprecated:
    Limma should be used through StatTest
 */
@Service
class LimmaRunner() : CommonRunner {

    @Autowired
    private lateinit var stepLifecycle: StepLifecycleService

    private val gson = Gson()

    val version = "DEPRECATED_1.0"

    @Autowired
    var asyncLimmaRunner: AsyncLimmaRunner? = null

    @Autowired
    var limmaPdf: LimmaPdf? = null

    override var type: AnalysisStepType? = AnalysisStepType.LIMMA

    override fun getParameters(step: AnalysisStep?): LimmaParams {
        return if(step?.parameters != null) gson.fromJson(step.parameters, LimmaParams().javaClass) else LimmaParams()
    }

    override fun createPdf(step: AnalysisStep, pdf: PdfDocument, plotWidth: Float, stepNr: Int): Div? {
        return limmaPdf?.createPdf(step, pdf, plotWidth, stepNr)
    }

    override fun run(oldStepId: Int, step: AnalysisStep?, params: String?): AnalysisStep {
        val newStep = stepLifecycle.runCommonStep(type!!, version, oldStepId, true, step, params)
           asyncLimmaRunner?.runAsync(oldStepId, newStep)
        return newStep!!
    }

    override fun getCopyDifference(step: AnalysisStep, origStep: AnalysisStep?): String? {
        val params = getParameters(step)
        val origParams = getParameters(origStep)

        return "Parameter(s) changed:"
            .plus(if (params.field != origParams.field) " [Use intensity column: ${params.field}]" else "")
            .plus(if (params.signThres != origParams.signThres) " [Significance threshold: ${params.field}]" else "")
    }

}