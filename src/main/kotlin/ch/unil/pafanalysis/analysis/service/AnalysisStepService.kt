package ch.unil.pafanalysis.analysis.service

import ch.unil.pafanalysis.analysis.model.*
import ch.unil.pafanalysis.analysis.steps.StepRunnerRegistry
import ch.unil.pafanalysis.analysis.steps.EchartsPlot
import ch.unil.pafanalysis.analysis.steps.boxplot.BoxPlot
import ch.unil.pafanalysis.analysis.steps.initial_result.InitialResult
import ch.unil.pafanalysis.common.*
import ch.unil.pafanalysis.html_plot.HtmlPlot
import com.google.gson.Gson
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.env.Environment
import org.springframework.stereotype.Service
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.exists
import kotlin.io.path.pathString

@Service
class AnalysisStepService {

    val gson = Gson()

    @Autowired
    private var columnInfoRepository: ColumnInfoRepository? = null

    @Autowired
    private var analysisStepRepo: AnalysisStepRepository? = null

    @Autowired
    private var env: Environment? = null

    @Autowired
    private var stepRunnerRegistry: StepRunnerRegistry? = null

    @Autowired
    private var asyncAnaysisStepService: AsyncAnalysisStepService? = null

    @Autowired
    private var echartsServer: EchartsServer? = null

    @Autowired
    private var htmlPlot: HtmlPlot? = null


    fun updatePlotOptions(stepId: Int, echartsPlot: EchartsPlot): String? {
        return if(analysisStepRepo?.existsById(stepId) == true){
            val step = analysisStepRepo?.findById(stepId)!!
            stepRunnerRegistry?.getRunner(step.type)?.updatePlotOptions(step, echartsPlot)
        }else null
    }

    fun duplicateAnalysisSteps(
        sortedSteps: List<AnalysisStep>,
        newAnalysis: Analysis,
        copyAllSteps: Boolean
    ) {

        var stepBefore: AnalysisStep? = null
        val fltSteps = if(copyAllSteps) sortedSteps else listOf(sortedSteps.first().copy(nextId = null))

        val columnInfo = columnInfoRepository?.saveAndFlush(fltSteps.first().columnInfo!!.copy(id = 0))

        val copiedSteps = fltSteps.map { step: AnalysisStep ->
                stepBefore = copyAnalysisStep(analysisStep = step, stepBefore = stepBefore, newAnalysis = newAnalysis, columnInfo = columnInfo)
                stepBefore
        }

        val analysisSteps = setCorrectNextIds(copiedSteps)
        asyncAnaysisStepService?.copyDuplicatedStepFiles(analysisSteps, newAnalysis.id)
    }

    fun setCorrectNextIds(copiedSteps: List<AnalysisStep?>): List<AnalysisStep> {
        val nrSteps = copiedSteps.size - 1
        return copiedSteps.mapIndexed { i, step ->
            if (i < nrSteps) {
                analysisStepRepo?.saveAndFlush(step!!.copy(nextId = copiedSteps[i + 1]!!.id))!!
            } else {
                step!!
            }
        }
    }

    fun copyAnalysisStep(analysisStep: AnalysisStep, stepBefore: AnalysisStep?, newAnalysis: Analysis, columnInfo: ColumnInfo?): AnalysisStep? {
        return analysisStepRepo?.saveAndFlush(
            analysisStep.copy(
                id = 0,
                analysis = newAnalysis,
                beforeId = stepBefore?.id,
                copyFromId = analysisStep.id,
                stepHash = null,
                columnInfo = columnInfo
            )
        )
    }

    fun deleteFollowingSteps(stepId: Int): Int? {
        val step: AnalysisStep = analysisStepRepo?.findById(stepId)!!
        var followingStepId: Int? = step.nextId
        var nrDeleted = 0

        while(followingStepId != null){
            val thisStep = analysisStepRepo?.findById(followingStepId)
            if(thisStep != null){
                followingStepId = thisStep.nextId
                deleteDirectory(Path.of(getOutputRoot(step.analysis?.result?.type)?.plus(thisStep.resultPath)))
                analysisStepRepo?.deleteById(thisStep.id!!)
                nrDeleted += 1
            }
        }

        analysisStepRepo?.saveAndFlush(step.copy(nextId = null))
        return nrDeleted
    }

    fun deleteStep(stepId: Int, relinkRemaining: Boolean? = true): Int? {
        val step: AnalysisStep = analysisStepRepo?.findById(stepId)!!
        var after: AnalysisStep? = null

        if (relinkRemaining == true) {
            val before: AnalysisStep? = if (step.beforeId != null) analysisStepRepo?.findById(step.beforeId) else null
            after = if (step.nextId != null) analysisStepRepo?.findById(step.nextId) else null

            if (before != null) {
                if (after != null) {
                    analysisStepRepo?.saveAndFlush(after.copy(beforeId = before.id))
                    analysisStepRepo?.saveAndFlush(before.copy(nextId = after.id))
                } else {
                    analysisStepRepo?.saveAndFlush(before.copy(nextId = null))
                }
            }
        }

        deleteDirectory(Path.of(getOutputRoot(step.analysis?.result?.type)?.plus(step.resultPath)))
        val res: Int? = analysisStepRepo?.deleteById(stepId)

        if (relinkRemaining == true && after !== null) {
            asyncAnaysisStepService?.setAllStepsStatus(after, AnalysisStepStatus.IDLE)

            stepRunnerRegistry?.getRunner(after.type)?.run(
                after.beforeId!!,
                after
            )
        }

        return res
    }

    fun getOutputRoot(resultType: String?): String? {
        return env?.getProperty("output.path")
    }

    fun deleteDirectory(directory: Path?): List<Boolean> {
        return if (directory != null && directory.exists()) {
            Files.walk(directory)
                .sorted(Comparator.reverseOrder())
                .map { it.toFile() }
                .map { it.delete() }.toList()
        } else {
            emptyList<Boolean>()
        }
    }

    fun updateComment(analysisStepId: Int, comment: String?): Boolean? {
        val analysisStep = analysisStepRepo?.findById(analysisStepId)
        val step = analysisStepRepo?.saveAndFlush(analysisStep!!.copy(comments = comment))
        return step != null
    }

    fun getTable(analysisStepId: Int, selCols: List<Int>? = null, selRows: Set<Int>? = null): String? {
        val analysisStep = analysisStepRepo?.findById(analysisStepId)
        val origTable = env?.getProperty("output.path").plus(analysisStep?.resultTablePath)
        return if(selCols != null || selRows != null){
            val tableContent = ReadTableData().getTableWithoutHeaders(origTable)
            val newTable = Table(
                headers = tableContent?.headers?.filterIndexed{ i, _ -> selCols == null || selCols.contains(i)}?.mapIndexed{i, a -> a.copy(idx = i)},
                cols = tableContent?.cols?.filterIndexed{ i, _ -> selCols == null || selCols.contains(i)}
                    ?.map{ col -> if(selRows == null) col else col.filterIndexed{ r, _ -> selRows.contains(r)} })
            val newTablePath = kotlin.io.path.createTempFile().toString()
            WriteTableData().write(newTablePath, newTable)
            newTablePath
        } else origTable
    }

    fun getZip(stepId: Int, svg: Boolean?, png: Boolean?, html: Boolean?, zoom: Int = 4): String? {
        val step = analysisStepRepo?.findById(stepId)
        val resultDir = env?.getProperty("output.path").plus(step?.resultPath)
        val name = step?.id.toString().plus("-").plus(step?.type)
        val dataDir: Path = Files.createDirectories(Path("$resultDir/$name"))

        if(svg == true){
            val (width, height, _) = PlotSizeHelper.getSvgDimension(step?.type, zoomFactor = zoom)
            echartsServer?.getSvgPlot(step, "${step?.resultPath}/$name/$name.svg", width = width, height = height)
        }

        if(png == true){
            val (width, height, zoom) = PlotSizeHelper.getPngDimension(step?.type, zoomFactor = zoom)
            echartsServer?.getPngPlot(step, "${step?.resultPath}/$name/$name.png", width, height, zoom)
        }

        if(html == true){
            htmlPlot?.getHtmlPlot(step, "${step?.resultPath}/$name/$name.html", name)
        }

        return ZipTool().zipDir(dataDir.pathString, "$name.zip", resultDir, false)
    }

    fun filterExisting(stepIds: List<Int?>): List<Int> {
        return stepIds.filter{ id ->
            if(id != null){
                analysisStepRepo?.existsById(id) == true
            }else{
                false
            }
        }.map{it!!}
    }

    fun getGeneratedFile(stepId: Int): File?{
        val step = analysisStepRepo?.findById(stepId)
        return if(step?.type == AnalysisStepType.INITIAL_RESULT.value){
            val initialResult = gson.fromJson(step.results, InitialResult::class.java)
            if(initialResult?.qcPath != null){
                val qcFile = File(env?.getProperty("output.path") + initialResult.qcPath)
                if(qcFile.exists()) qcFile else null
            } else null
        } else null
    }

}