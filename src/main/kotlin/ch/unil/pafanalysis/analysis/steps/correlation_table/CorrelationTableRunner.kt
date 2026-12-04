package ch.unil.pafanalysis.analysis.steps.correlation_table

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.analysis.model.AnalysisStepType
import ch.unil.pafanalysis.analysis.steps.CommonRunner
import ch.unil.pafanalysis.analysis.steps.EchartsPlot
import ch.unil.pafanalysis.analysis.steps.boxplot.BoxPlot
import ch.unil.pafanalysis.analysis.steps.one_d_enrichment.OneDEnrichment
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.layout.element.Div
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Lazy
import org.springframework.core.env.Environment
import org.springframework.stereotype.Service
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import ch.unil.pafanalysis.analysis.steps.StepLifecycleService
import ch.unil.pafanalysis.analysis.service.AnalysisStepRepository
import com.google.gson.Gson

@Service
class CorrelationTableRunner() : CommonRunner {

    @Autowired
    private lateinit var stepLifecycle: StepLifecycleService

    @Autowired
    private var analysisStepRepository: AnalysisStepRepository? = null

    private val gson = Gson()

    val version = "1.0"

    @Lazy
    @Autowired
    var asyncRunner: AsyncOneCorrelationTableRunner? = null

    @Autowired
    var correlantionTablePdf: CorrelationTablePdf? = null

    override var type: AnalysisStepType? = AnalysisStepType.CORRELATION_TABLE

    @Autowired
    private var env: Environment? = null

    private fun getOutputPath(): String? {
        return env?.getProperty("output.path")
    }

    override fun getParameters(step: AnalysisStep?): CorrelationTableParams {
        return if (step?.parameters != null) gson.fromJson(
            step?.parameters,
            CorrelationTableParams().javaClass
        ) else CorrelationTableParams()
    }

    override fun createPdf(step: AnalysisStep, pdf: PdfDocument, pageWidth: Float, stepNr: Int): Div? {
        return correlantionTablePdf?.createPdf(step, pdf, pageWidth, stepNr)
    }

    override fun run(oldStepId: Int, step: AnalysisStep?, params: String?): AnalysisStep {
        val newStep = stepLifecycle.runCommonStep(type!!, version, oldStepId, false, step, params)
        asyncRunner?.runAsync(oldStepId, newStep)
        return newStep!!
    }

    override fun getCopyDifference(step: AnalysisStep, origStep: AnalysisStep?): String? {
        val params = getParameters(step)
        val origParams = getParameters(origStep)
        val corrType = if(params.correlationType == CorrelationType.PEARSON.value) "Pearson" else "Spearman"

        return if (params.correlationType != origParams.correlationType) "Parameter(s) changed: [Correlation method: ${corrType}]" else ""
    }

    override fun getOtherTableName(idx: Int): String? {
        return "Correlation-table-$idx.txt"
    }

    override fun getOtherTable(step: AnalysisStep?, tableDir: String, idx: Int): File {
        val result: CorrelationTable = gson.fromJson(step?.results, CorrelationTable().javaClass)
        val enrichmentResFilePath = getOutputPath() + step?.resultPath + "/" + result.correlationTable
        val outFile = File("$tableDir/Correlation-table-$idx.txt")
        File(enrichmentResFilePath).copyTo(outFile)
        return outFile
    }

    override fun getResultByteArray(step: AnalysisStep?): ByteArray? {
        val result: CorrelationTable = gson.fromJson(step?.results, CorrelationTable().javaClass)
        val enrichmentResFilePath = getOutputPath() + step?.resultPath + "/" + result.correlationTable
        val inputStream: InputStream = FileInputStream(enrichmentResFilePath)
        return inputStream.readAllBytes()
    }

    override fun updatePlotOptions(step: AnalysisStep, echartsPlot: EchartsPlot): String {
        val newResults = gson.fromJson(step.results, CorrelationTable().javaClass).copy(plot = echartsPlot)
        val newStep = step.copy(results = gson.toJson(newResults))
        analysisStepRepository?.saveAndFlush(newStep)
        return echartsPlot.echartsHash.toString()
    }

    override fun getResult(step: AnalysisStep?): String? {
        val res = gson.fromJson(step?.results, CorrelationTable().javaClass)
        val withoutPlot = res.copy(plot = null)
        return gson.toJson(withoutPlot)
    }
}