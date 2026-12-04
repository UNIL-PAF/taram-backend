package ch.unil.pafanalysis.analysis.steps

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.analysis.model.AnalysisStepType
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.layout.element.Div
import java.io.File

interface CommonRunner {
    /** The step type this runner handles; used by [StepRunnerRegistry] to find it. */
    val type: AnalysisStepType?

    fun run(oldStepId: Int, step: AnalysisStep? = null, params: String? = null): AnalysisStep

    fun updatePlotOptions(step: AnalysisStep, echartsPlot: EchartsPlot): String {
        throw Exception("'updatePlotOptions' is not implemented for this Runner [${step?.type}].")
    }

    fun createPdf(step: AnalysisStep, pdf: PdfDocument, plotWidth: Float, stepNr: Int): Div?

    fun getCopyDifference(step: AnalysisStep, origStep: AnalysisStep?): String?

    fun getResultByteArray(step: AnalysisStep?): ByteArray? {
        throw Exception("'getResultByteArray' is not implemented for [${step?.type}].")
    }

    fun getOtherTable(step: AnalysisStep?, tableDir: String, idx: Int): File? {
        throw Exception("'getOtherTable' is not implemented for [${step?.type}].")
    }

    fun getOtherTableName(idx: Int): String? {
        throw Exception("'getOtherTableName' is not implemented for this type.")
    }

    fun switchSel(step: AnalysisStep?, selId: String): List<String>? {
        throw StepException("Cannot select items for [$step?.type].")
    }

    fun getResult(step: AnalysisStep?): String? {
        throw StepException("getResult is not implemented for [$step?.type].")
    }

    /** The parsed parameters of [step]; their string form is hashed to detect parameter changes. */
    fun getParameters(step: AnalysisStep?): Any? {
        throw RuntimeException("Cannot parse parameters for type [${step?.type}]")
    }

    /** The proteins selected in [step] with their optional color, for steps that support selecting proteins. */
    fun getSelProts(step: AnalysisStep?): List<Pair<String, String?>>? = null

}