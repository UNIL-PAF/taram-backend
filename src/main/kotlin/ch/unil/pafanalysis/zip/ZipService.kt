package ch.unil.pafanalysis.zip

import ch.unil.pafanalysis.analysis.model.Analysis
import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.analysis.model.AnalysisStepType
import ch.unil.pafanalysis.analysis.service.AnalysisRepository
import ch.unil.pafanalysis.analysis.service.AnalysisService
import ch.unil.pafanalysis.analysis.service.AnalysisStepService
import ch.unil.pafanalysis.analysis.steps.StepRunnerRegistry
import ch.unil.pafanalysis.analysis.steps.StepException
import ch.unil.pafanalysis.analysis.steps.StepNames
import ch.unil.pafanalysis.analysis.steps.add_column.AddColumnParams
import ch.unil.pafanalysis.analysis.steps.initial_result.InitialResult
import ch.unil.pafanalysis.common.EchartsServer
import ch.unil.pafanalysis.common.PlotSizeHelper
import ch.unil.pafanalysis.common.ZipTool
import ch.unil.pafanalysis.html_plot.HtmlPlot
import ch.unil.pafanalysis.pdf.PdfService
import ch.unil.pafanalysis.results.model.Result
import ch.unil.pafanalysis.results.model.ResultType
import com.google.gson.Gson
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.env.Environment
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Service
import java.io.File
import java.nio.file.Files
import kotlin.io.path.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.pathString
import java.nio.file.StandardCopyOption.*
import kotlin.io.path.*
import kotlin.math.roundToInt


@Service
class ZipService {

    @Autowired
    private lateinit var gson: Gson

    @Autowired
    private var analysisRepo: AnalysisRepository? = null

    @Autowired
    private var analysisService: AnalysisService? = null

    @Autowired
    private var analysisStepService: AnalysisStepService? = null

    @Autowired
    private var pdfService: PdfService? = null

    @Autowired
    private var echartsServer: EchartsServer? = null

    @Autowired
    private var stepRunnerRegistry: StepRunnerRegistry? = null

    @Autowired
    private var env: Environment? = null

    @Autowired
    private var htmlPlot: HtmlPlot? = null

    fun createZip(analysisId: Int, zipSelection: ZipDataSelection): File {
        val analysis = analysisRepo?.findById(analysisId)
        val steps = analysisService?.sortAnalysisSteps(analysis?.analysisSteps)

        val zipName = prettyName(analysis?.result?.name + if(analysis?.name != null) ("-" + analysis.name) else "")
        val zipDir = createZipDir(zipName)

        createPdf(analysisId, zipSelection, "$zipDir/$zipName.pdf")
        createPlots(steps, zipSelection, zipDir)
        createTables(steps, zipSelection, zipDir)
        createSummary(steps, zipSelection, zipDir)
        createToolParams(analysis, zipDir)
        addDocs(zipDir)

        return File(ZipTool().zipDir(zipDir, "$zipName.zip", createTempDirectory().pathString, true))
    }

    private fun createToolParams(analysis: Analysis?, zipDir: String){
        val result = analysis?.result
        val resultType = result?.type ?: throw StepException("No result type defined.")
        val resultPathName = when(resultType){
            ResultType.MaxQuant.value -> "result.path.maxquant"
            ResultType.Spectronaut.value -> "result.path.spectronaut"
            ResultType.FragPipe.value -> "result.path.fragpipe"
            else -> throw StepException("No result type defined.")
        }
        val resultPath = Path(env?.getProperty(resultPathName).plus(result.path))

        val paramsDir = "$zipDir/${resultType.lowercase()}_params"
        File(paramsDir).mkdir()

        val extensions =  when(resultType){
            ResultType.MaxQuant.value -> emptyList()
            ResultType.Spectronaut.value -> listOf(".params", ".setup.txt", ".log.txt")
            ResultType.FragPipe.value -> emptyList()
            else -> throw StepException("No result type defined.")
        }

        val exactMatches = when(resultType){
            ResultType.MaxQuant.value -> listOf("mqpar.xml", "parameters.txt", "summary.txt")
            ResultType.Spectronaut.value -> emptyList()
            ResultType.FragPipe.value -> listOf("fragpipe.workflow")
            else -> throw StepException("No result type defined.")
        }

        if(!resultPath.exists()){
            throw StepException("Directory [/${result.path}] does not exist. Please adapt the File path for ${result.name} if necessary.")
        }

        Files.list(resultPath).use { stream ->
            stream.filter { a -> a.isRegularFile() && (extensions.any { a.name.endsWith(it, ignoreCase = true) } || exactMatches.any { it == a.name}) }
                .forEach { src ->
                    val dest = Path(paramsDir).resolve(src.fileName)
                    val opts = arrayOf(COPY_ATTRIBUTES)
                    Files.copy(src, dest, *opts)
                }
        }

        if(resultType == ResultType.MaxQuant.value) copyPtxQcReport(analysis, paramsDir)
    }

    private fun copyPtxQcReport(analysis: Analysis?, paramsDir: String){
        // get the initial-result
        val initialRes = analysis?.analysisSteps?.first()
        val initialResRes = gson.fromJson(initialRes?.results, InitialResult::class.java)
        val pdfPath = initialResRes.qcPath?.replace(".html", ".pdf")
        val pdfFile = File(env?.getProperty("output.path") +  pdfPath)
        if(pdfFile.exists()){pdfFile.copyTo(File("$paramsDir/${pdfFile.name}"), false)}
    }

    private fun addDocs(zipDir: String){
        val docName = "MS_guide_2026_v6.pdf"
        val docPath = "/resources/docs/$docName"
        val serverFile = File(ClassPathResource(docPath).path)
        val docFile = if(serverFile.exists()) serverFile else File(ClassPathResource("/src/main$docPath").path)
        docFile.copyTo(File("$zipDir/$docName"))
    }

    private fun prettyName(s: String): String {
        return s.replace("\\s+".toRegex(), "-").replace("--+".toRegex(), "-").replace(Regex("[^A-Za-z0-9_-]"), "_")
    }

    private fun createZipDir(dirName: String): String {
        val tmpDir =  createTempDirectory()
        val zipDir = tmpDir.pathString+"/"+dirName
        File(zipDir).mkdir()
        return zipDir
    }

    private fun createPdf(analysisId: Int, zipSelection: ZipDataSelection, pdfPath: String){
        val pdfFile = pdfService?.createPdf(analysisId, zipSelection)
        pdfFile?.copyTo(File(pdfPath))
        pdfFile?.delete()
    }

    private fun createSummary(steps: List<AnalysisStep>?, zipSelection: ZipDataSelection, zipDir: String) {
        val sep = "\t"

        File("$zipDir/summary.txt").printWriter().use { out ->
            // header
            val header = listOf("Id", "Step", "Table", "Plots").joinToString(separator = sep)
            out.println(header)

            steps?.forEachIndexed { i, step ->
                if (zipSelection.steps != null && zipSelection.steps.contains(step.id!!)) {
                    val idx = i + 1
                    val mainTable = if (zipSelection.mainTables?.contains(step.id) == true) listOf("tables/Table-$idx.txt") else emptyList()
                    val specialTable = if (zipSelection.specialTables?.contains(step.id) == true) listOf("tables/" + stepRunnerRegistry?.getRunner(
                        step.type
                    )?.getOtherTableName(idx)) else emptyList()
                    val plots = if (zipSelection.plots?.contains(step.id) == true) {
                        val plotBase = "plots/$idx-${step.type}"
                        "$plotBase.png;$plotBase.svg"
                    } else ""
                    val row =
                        listOf(idx.toString(), StepNames.getName(step.type), mainTable.plus(specialTable).joinToString(separator = ";"), plots).joinToString(separator = sep)
                    out.println(row)
                }
            }
        }
    }

    private fun createTables(steps: List<AnalysisStep>?, zipSelection: ZipDataSelection, zipDir: String){
        val tableDir = "$zipDir/tables"
        File(tableDir).mkdir()

        steps?.forEachIndexed{ i, step ->
            val idx = i+1
            if(zipSelection.mainTables?.contains(step.id) == true) {
                val origTableFile = analysisStepService?.getTable(step.id!!)
                File(origTableFile).copyTo(File("$tableDir/Table-$idx.txt"))
            }
            if(zipSelection.specialTables?.contains(step.id) == true) {
                stepRunnerRegistry?.getRunner(step.type)?.getOtherTable(step, tableDir, idx)
            }
        }
    }

    private fun createPlots(steps: List<AnalysisStep>?, zipSelection: ZipDataSelection, zipDir: String){
        val plotDir = "$zipDir/plots"
        File(plotDir).mkdir()
        File("$plotDir/svg").mkdir()
        File("$plotDir/png").mkdir()
        File("$plotDir/html").mkdir()

        steps?.forEachIndexed{ i, step ->
            if(zipSelection.plots?.contains(step.id) == true){
                getPlot(step, i+1, "$plotDir/")
            }
        }
    }

    private fun getPlotNames(type: String?): String {
        return when(type){
            AnalysisStepType.UMAP.value -> "UMAP-plot"
            AnalysisStepType.PCA.value -> "PCA-plot"
            else -> StepNames.getName(type)
        }.replace(" ", "-")
    }



    private fun getPlot(step: AnalysisStep?, idx: Int, path: String){
        val resultDir = env?.getProperty("output.path").plus(step?.resultPath)
        val resName = getPlotNames(step?.type).plus("-").plus(idx)

        val svgSize = PlotSizeHelper.getSvgDimension(step?.type, zoomFactor = 4)
        echartsServer?.getSvgPlot(step, "${step?.resultPath}/$resName.svg", svgSize.width, svgSize.height)

        val pngSize = PlotSizeHelper.getDefaultPngDimension(step?.type)
        echartsServer?.getPngPlot(step, "${step?.resultPath}/$resName.png", pngSize.width, pngSize.height, pngSize.zoom)

        htmlPlot?.getHtmlPlot(step, "${step?.resultPath}/$resName.html", resName)

        // move generated files
        File("$resultDir/$resName.svg").copyTo(File("$path/svg/$resName.svg"))
        File("$resultDir/$resName.png").copyTo(File("$path/png/$resName.png"))
        File("$resultDir/$resName.html").copyTo(File("$path/html/$resName.html"))

        // delete original files
        File("$resultDir/$resName.svg").delete()
        File("$resultDir/$resName.png").delete()
        File("$resultDir/$resName.html").delete()
    }

}

