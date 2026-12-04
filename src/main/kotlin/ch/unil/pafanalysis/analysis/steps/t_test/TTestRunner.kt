package ch.unil.pafanalysis.analysis.steps.t_test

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
    T-test should be used through StatTest
 */
@Service
class TTestRunner() : CommonRunner {

    @Autowired
    private lateinit var stepLifecycle: StepLifecycleService

    private val gson = Gson()

    val version = "DEPRECATED_1.0"

    @Autowired
    var asyncTTestRunner: AsyncTTestRunner? = null

    @Autowired
    var tTestPdf: TTestPdf? = null

    override var type: AnalysisStepType? = AnalysisStepType.T_TEST

    override fun getParameters(step: AnalysisStep?): TTestParams {
        return if(step?.parameters != null) gson.fromJson(step?.parameters, TTestParams().javaClass) else TTestParams()
    }

    override fun createPdf(step: AnalysisStep, pdf: PdfDocument, plotWidth: Float, stepNr: Int): Div? {
        return tTestPdf?.createPdf(step, pdf, plotWidth, stepNr)
    }

    override fun run(oldStepId: Int, step: AnalysisStep?, params: String?): AnalysisStep {
        val newStep = stepLifecycle.runCommonStep(type!!, version, oldStepId, true, step, params)
           asyncTTestRunner?.runAsync(oldStepId, newStep)
        return newStep!!
    }

    private fun getTestString(equalVariance: Boolean?): String {
        return if(equalVariance == false) "Welch's t-test" else "Student's t-test"
    }

    override fun getCopyDifference(step: AnalysisStep, origStep: AnalysisStep?): String? {
        val params = getParameters(step)
        val origParams = getParameters(origStep)

        return "Parameter(s) changed:"
            .plus(if (params.field != origParams?.field) " [Use intensity column: ${params.field}]" else "")
            .plus(if (params.signThres != origParams?.signThres) " [Significance threshold: ${params.field}]" else "")
            .plus(if (params.multiTestCorr != origParams?.multiTestCorr) " [Multiple testing correction: ${params.multiTestCorr}]" else "")
            .plus(if (params.equalVariance != origParams?.equalVariance) " [${getTestString(params.equalVariance)}]" else "")
    }

}