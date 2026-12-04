package ch.unil.pafanalysis.analysis.steps.initial_result

import ch.unil.pafanalysis.analysis.model.*
import ch.unil.pafanalysis.analysis.service.ColumnInfoService
import ch.unil.pafanalysis.analysis.steps.CommonResult
import ch.unil.pafanalysis.analysis.steps.StepException
import ch.unil.pafanalysis.analysis.steps.initial_result.fragpipe.AdaptFragPipeTable
import ch.unil.pafanalysis.analysis.steps.initial_result.fragpipe.InitialFragPipeRunner
import ch.unil.pafanalysis.analysis.steps.initial_result.maxquant.AdaptMaxQuantTable
import ch.unil.pafanalysis.analysis.steps.initial_result.maxquant.InitialMaxQuantRunner
import ch.unil.pafanalysis.analysis.steps.initial_result.maxquant.MaxQuantGeneParsing
import ch.unil.pafanalysis.analysis.steps.initial_result.spectronaut.AdaptSpectronautTable
import ch.unil.pafanalysis.analysis.steps.initial_result.spectronaut.InitialSpectronautRunner
import ch.unil.pafanalysis.common.Crc32HashComputations
import ch.unil.pafanalysis.common.ReadTableData
import ch.unil.pafanalysis.common.Table
import ch.unil.pafanalysis.common.WriteTableData
import ch.unil.pafanalysis.results.model.ResultType
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Service
import java.io.File
import java.sql.Timestamp
import ch.unil.pafanalysis.analysis.steps.StepLifecycleService
import ch.unil.pafanalysis.analysis.steps.StepPaths
import ch.unil.pafanalysis.analysis.service.AnalysisStepRepository
import ch.unil.pafanalysis.analysis.service.ColumnInfoRepository
import com.google.gson.Gson

@Service
class AsyncInitialResultRunner() {

    @Autowired
    private lateinit var stepLifecycle: StepLifecycleService

    @Autowired
    private lateinit var stepPaths: StepPaths

    @Autowired
    private var analysisStepRepository: AnalysisStepRepository? = null

    @Autowired
    private var columnInfoRepository: ColumnInfoRepository? = null

    private val gson = Gson()

    private val readTable = ReadTableData()
    private val writeTable = WriteTableData()

    @Autowired
    private var initialSpectronautRunner: InitialSpectronautRunner? = null

    @Autowired
    private var columnInfoService: ColumnInfoService? = null

    @Autowired
    private var ptxQcComputation: PtxQcComputation? = null

    @Async
    fun run(emptyStep: AnalysisStep?): AnalysisStep?{
        val stepWithPath = stepPaths.setMainPaths(emptyStep?.analysis, emptyStep)

        val step: AnalysisStep? = try {
            val s = prepareInitialTable(stepWithPath)
            val qcPath = if(s?.analysis?.result?.runPTXQC == true) ptxQcComputation?.run(s) else null
            if(qcPath != null){
                val initialResult: InitialResult = gson.fromJson(s?.results, InitialResult::class.java)
                val newInitialResult = initialResult.copy(qcPath = qcPath)
                s?.copy(results = gson.toJson(newInitialResult))
            } else s
        } catch (e: Exception) {
            e.printStackTrace()
            emptyStep?.copy(status = AnalysisStepStatus.ERROR.value, error = e.message)
        }

        if (step != null) {
            return analysisStepRepository?.saveAndFlush(step)
        } else {
            throw RuntimeException("Could not create/save initial_result.")
        }
    }

    @Async
    fun updateColumnParams(analysisStep: AnalysisStep, params: String) {

        try {
            val logger: Logger = LoggerFactory.getLogger(AsyncInitialResultRunner::class.java)

            val oldExpDetails = analysisStep.columnInfo?.columnMapping?.experimentDetails
            val colMapping: ColumnMapping = gson.fromJson(params, ColumnMapping::class.java)

            val allExpNamesExist = colMapping.experimentNames?.all { expNames ->
                analysisStep.columnInfo?.columnMapping?.experimentNames?.contains(expNames) == true
            }

            if (allExpNamesExist != true) {
                logger.info("Warning: some experiment names are not in this analysis.")
            }

            // if there are groups defined and some experiments not in any groups, we set them as not selected.
            val newExpDetails: Map<String, ExpInfo>? = if (colMapping.groupsOrdered?.isNotEmpty() == true) {
                colMapping.experimentDetails?.mapValues { a -> if (a.value.group == null) a.value.copy(isSelected = false) else a.value }
            } else colMapping.experimentDetails

            val initialResult: InitialResult? = gson.fromJson(analysisStep.results, InitialResult::class.java)

            // if there is no initial table we have to create it
            val (initialTable, initialCommonRes) = if(initialResult?.initialCommonResult == null || initialResult.initialTablePath == null) {
                val originalTableAndInfo = getOriginalTableAndInfo(analysisStep)
                if(originalTableAndInfo?.table != null) writeTable.write(stepPaths.getOutputRoot() + originalTableAndInfo.tablePath, originalTableAndInfo.table)
                Pair(originalTableAndInfo?.table, originalTableAndInfo?.commonResult)
            }else{
                val existingInitialTable = ReadTableData().getTable(stepPaths.getOutputRoot() + initialResult.initialTablePath, initialResult.initialCommonResult.headers)
                Pair(existingInitialTable, initialResult.initialCommonResult)
            }

            val newHeaderOrder: List<Int?>? = getNewHeaderOrder(newExpDetails, initialCommonRes?.headers)
            val newHeaders: List<Header>? =
                updateHeaders(newExpDetails, initialCommonRes?.headers, oldExpDetails, newHeaderOrder)

            val (newTablePath, newTableHash, fltHeaders) = updateResFileX(analysisStep, newHeaders, newHeaderOrder, initialTable, newExpDetails)

            val newColumnMapping: ColumnMapping? =
                analysisStep.columnInfo?.columnMapping?.copy(
                    experimentDetails = newExpDetails,
                    intCol = colMapping.intCol,
                    groupsOrdered = colMapping.groupsOrdered,
                    experimentNames = colMapping.experimentNames
                )

            val columnHash = Crc32HashComputations().computeStringHash(newColumnMapping.toString())
            val newColumnInfo: ColumnInfo? =
                analysisStep.columnInfo?.copy(columnMapping = newColumnMapping, columnMappingHash = columnHash)
            columnInfoRepository?.saveAndFlush(newColumnInfo!!)
            val newCommonRes = analysisStep.commonResult?.copy(headers = fltHeaders)

            val finalStep = analysisStep.copy(
                status = AnalysisStepStatus.DONE.value,
                commonResult = newCommonRes,
                resultTableHash = newTableHash,
                resultTablePath = newTablePath
            )

            analysisStepRepository?.saveAndFlush(finalStep)

            stepLifecycle.updateNextStep(finalStep)
        }catch (e: Exception) {
            e.printStackTrace()
            val stepWithError = analysisStep.copy(status = AnalysisStepStatus.ERROR.value, error = "Something went wrong while changing groups.")
            analysisStepRepository?.saveAndFlush(stepWithError)
        }
    }

    private fun createInitialTable(table: Table, stepPath: String?): String?{
        val initialTablePath = "$stepPath/initial_table.txt"
        val fullPath = stepPaths.getOutputRoot()?.plus(initialTablePath)
        return if(fullPath !== null){
            writeTable.write(fullPath, table)
            initialTablePath
        }else null
    }

    data class OriginalTableAndInfo(
        val table: Table,
        val tablePath: String,
        val columnInfo: ColumnInfo,
        val commonResult: CommonResult,
        val mqGeneParsing: MaxQuantGeneParsing?
    )

    private fun getOriginalTableAndInfo(analysisStep: AnalysisStep?): OriginalTableAndInfo?{
        val resultType = ResultType.fromValue(analysisStep?.analysis?.result?.type)
        val outputRoot = stepPaths.getOutputRoot()
        val sourcePath = stepPaths.getResultPath(analysisStep?.analysis)
        val result = analysisStep?.analysis?.result

        val newTable = copyResultsTable(outputRoot?.plus(analysisStep?.resultPath), result?.resFile, sourcePath, resultType)
        val (columnInfo, commonResOrig) =
            columnInfoService?.createColumnInfo(sourcePath + "/" + result?.resFile, sourcePath, resultType)!!

        val origTable = readTable.getTable(newTable.path, commonResOrig.headers)

        val (maxQuantGeneParsingStatus, adaptedTable) = when(resultType){
            ResultType.Spectronaut -> Pair(null, AdaptSpectronautTable.adaptTable(origTable))
            ResultType.MaxQuant -> AdaptMaxQuantTable.adaptTable(origTable)
            ResultType.FragPipe -> Pair(null, AdaptFragPipeTable.adaptTable(origTable))
        }

        return if(adaptedTable == null) null else OriginalTableAndInfo(adaptedTable, "${analysisStep?.resultPath}/${newTable.name}", columnInfo,
            commonResOrig.copy(headers = adaptedTable.headers), maxQuantGeneParsingStatus)
    }

    private fun prepareInitialTable(analysisStep: AnalysisStep?): AnalysisStep?{
        val resultType = ResultType.fromValue(analysisStep?.analysis?.result?.type)
        val resultPath = stepPaths.getResultPath(analysisStep?.analysis)
        val originalTableAndInfo = getOriginalTableAndInfo(analysisStep)
            ?: throw StepException("Cannot parse the original table.")

        writeTable.write(stepPaths.getOutputRoot() + originalTableAndInfo.tablePath, originalTableAndInfo.table)
        val initialTablePath = createInitialTable(originalTableAndInfo.table, analysisStep?.resultPath)

        // save and flush columnInfo
        columnInfoRepository?.saveAndFlush(originalTableAndInfo.columnInfo)

        val newTableHash = Crc32HashComputations().computeFileHash(File(stepPaths.getOutputRoot() + originalTableAndInfo.tablePath))
        val freshResult = createInitialResult(resultPath, analysisStep?.analysis?.result?.resFile, resultType, originalTableAndInfo.table)?.copy(initialCommonResult = originalTableAndInfo.commonResult)
        val initialResult = freshResult?.copy(initialTablePath = initialTablePath)

        // for spectronaut we can try to get the groups from the setup
        val newColInfo = if(initialResult?.spectronautSetup != null){
            val newColumnInfo = initialSpectronautRunner?.matchSpectronautGroups(originalTableAndInfo.columnInfo, initialResult.spectronautSetup)
            columnInfoRepository?.saveAndFlush(newColumnInfo!!)
        } else originalTableAndInfo.columnInfo

        val newInitialResult = if(initialResult?.maxQuantParameters != null && originalTableAndInfo.mqGeneParsing != null){
            val newMaxQuantParams = initialResult.maxQuantParameters.copy(
                someGenesParsedFromFasta = if(originalTableAndInfo.mqGeneParsing == MaxQuantGeneParsing.Some) true else null,
                allGenesParsedFromFasta = if(originalTableAndInfo.mqGeneParsing == MaxQuantGeneParsing.All) true else null
            )
            initialResult.copy(maxQuantParameters = newMaxQuantParams)
        } else initialResult

        return analysisStep?.copy(
            resultTablePath = analysisStep.resultPath + "/" + File(originalTableAndInfo.tablePath).name,
            resultTableHash = newTableHash,
            status = AnalysisStepStatus.DONE.value,
            results = gson.toJson(newInitialResult),
            columnInfo = analysisStep.columnInfo ?: newColInfo,
            commonResult = analysisStep.commonResult ?: originalTableAndInfo.commonResult,
            tableNr = 1,
            nrProteinGroups = initialResult?.nrProteinGroups
        )
    }

    private fun updateResFileX(analysisStep: AnalysisStep?,
                              newHeaders: List<Header>?,
                              headerOrder: List<Int?>?,
                              initialTable: Table?,
                              newExpDetails: Map<String, ExpInfo>?): Triple<String?, Long?, List<Header>?> {
        // remove headerOrder positions with null
        val usedCols = initialTable?.cols?.filterIndexed { i, _ ->  headerOrder!![i] != null}
        val usedOrder = headerOrder?.filterNotNull()
        val newCols = usedCols?.mapIndexed { i, h -> usedOrder!![i] to h }?.sortedBy { it.first }?.map{it.second} ?: initialTable?.cols

        val (fltHeaders, fltIdx) = (newHeaders ?: emptyList()).fold(Pair(emptyList<Header>(), emptyList<Int>())){ acc, el ->
            if(el.experiment == null || (newExpDetails?.contains(el.experiment.name) == true && newExpDetails[el.experiment.name]?.isSelected == true)) {
                Pair(acc.first.plus(el), acc.second)
            }else{
                Pair(acc.first, acc.second.plus(el.idx))
            }
        }

        val colsFlt = newCols?.filterIndexed{i, _ -> !fltIdx.contains(i)}
        val corrIdxHeaders = fltHeaders.mapIndexed { i, h -> h.copy(idx = i)  }
        WriteTableData().write(stepPaths.getOutputRoot() + analysisStep?.resultTablePath, Table(headers = corrIdxHeaders, cols = colsFlt))

        val resultType = ResultType.fromValue(analysisStep?.analysis?.result?.type)
        val resTable =  stepPaths.getResultTablePath(
            modifiesResult = true,
            oldStep = analysisStep,
            oldTablePath = analysisStep?.resultTablePath,
            resultType = resultType,
        )

        return Triple(resTable.first, resTable.second, corrIdxHeaders)
    }

    private fun getNewHeaderOrder(experimentDetails: Map<String, ExpInfo>?, headers: List<Header>?): List<Int?>? {
        var expType: String? = null
        var fieldPos: Int? = null

        val newOrder: List<Int?>? = headers?.fold(emptyList()){acc, h ->
            val newIdx = if(h.experiment != null){
                val fieldIdx = experimentDetails?.get(h.experiment.name)?.idx
                if(expType == null || expType != h.experiment.field) {
                    expType = h.experiment.field
                    fieldPos = h.idx
                }
                if(fieldIdx == null) h.idx else fieldIdx + (fieldPos ?: return null)
            }else{
                if(expType != null){
                    expType = null
                    fieldPos = null
                }
                h.idx
            }
            acc.plus(newIdx)
        }
        return newOrder
    }

    private fun updateHeaders(experimentDetails: Map<String, ExpInfo>?,
                              headers: List<Header>?,
                              oldExpDetails: Map<String, ExpInfo>?,
                              headerOrder: List<Int?>?): List<Header>? {
        val newHeaders = headers?.map { h ->
            val oldExpInfo = oldExpDetails?.values?.find{ expD -> h.experiment?.name == expD.name}
            val expInfo = experimentDetails?.values?.find{ expD -> oldExpInfo?.originalName == expD.originalName}
            val exp = h.experiment?.copy(name = expInfo?.name)
            val headerName = if (exp != null) "${expInfo?.name}.${h.experiment.field}" else h.name
            h.copy(experiment = exp, name = headerName)
        }

        // remove headerOrder positions with null
        val usedHeaders = newHeaders?.filterIndexed { i, _ ->  headerOrder!![i] != null}
        val usedOrder = headerOrder?.filterNotNull()

        val orderedHeaders = usedHeaders?.mapIndexed { i, h -> usedOrder!![i] to h }?.sortedBy { it.first }?.map{it.second} ?: usedHeaders
        return orderedHeaders?.mapIndexed{ i, h -> h.copy(idx = i) }
    }

    private fun createInitialResult(
        resultPath: String?,
        resFile: String?,
        type: ResultType,
        table: Table?,
    ): InitialResult? {
        val initialRes = when (type){
            ResultType.MaxQuant -> InitialMaxQuantRunner.createInitialMaxQuantResult(resultPath, "/parameters.txt")
            ResultType.Spectronaut -> initialSpectronautRunner?.createInitialSpectronautResult(resultPath, resFile, table)
            ResultType.FragPipe -> InitialFragPipeRunner.createInitialResult(resultPath, "/fragpipe.workflow")
        }
        return initialRes?.copy(nrProteinGroups = table?.cols?.get(0)?.size)
    }

    private fun copyResultsTable(
        outputPath: String?,
        resultFile: String?,
        sourcePath: String?,
        resultType: ResultType
    ): File {
        val timestamp = Timestamp(System.currentTimeMillis())
        return copyResultTableWithName(outputPath, resultFile, sourcePath, timestamp, stepPaths.getResTableName(resultType))
    }

    private fun copyResultTableWithName(
        outputPath: String?,
        resultFile: String?,
        sourcePath: String?,
        timestamp: Timestamp,
        fileName: String?
    ): File {
        val originalTable = File("$sourcePath/$resultFile")
        val newTableName = "${fileName}_${timestamp.time}.txt"
        val newTable = File("$outputPath/$newTableName")
        originalTable.copyTo(newTable)
        return newTable
    }

}