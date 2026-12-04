package ch.unil.pafanalysis.analysis.steps

import ch.unil.pafanalysis.analysis.model.Analysis
import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.common.Crc32HashComputations
import ch.unil.pafanalysis.results.model.ResultType
import org.springframework.core.env.Environment
import org.springframework.stereotype.Service
import java.io.File
import java.sql.Timestamp
import kotlin.io.path.Path
import kotlin.io.path.copyTo

/**
 * Locations of input results and of the files produced by the analysis steps.
 */
@Service
class StepPaths(private val env: Environment) {

    fun getOutputRoot(): String? {
        return env.getProperty("output.path")
    }

    fun getResultPath(analysis: Analysis?): String? {
        val property = when (val resultType = ResultType.fromValue(analysis?.result?.type)) {
            ResultType.MaxQuant -> "maxquant"
            ResultType.Spectronaut -> "spectronaut"
            ResultType.FragPipe -> "fragpipe"
            else -> throw StepException("Analysis step [$resultType] not found.")
        }
        return env.getProperty("result.path.$property") + analysis?.result?.path
    }

    fun setMainPaths(analysis: Analysis?, emptyStep: AnalysisStep?): AnalysisStep? {
        val outputPath: String = analysis?.id.toString()
        val outputRoot = getOutputRoot()
        createResultDir(outputRoot?.plus(outputPath))

        val stepPath = "$outputPath/${emptyStep?.id}"
        createResultDir(outputRoot?.plus(stepPath))
        return emptyStep?.copy(resultPath = stepPath)
    }

    fun getResTableName(resType: ResultType): String {
        return when (resType) {
            ResultType.MaxQuant -> "proteinGroups"
            ResultType.Spectronaut -> "Report"
            ResultType.FragPipe -> "combined_protein"
        }
    }

    fun getResultTablePath(
        modifiesResult: Boolean?,
        oldStep: AnalysisStep?,
        oldTablePath: String?,
        resultType: ResultType
    ): Pair<String?, Long?> {
        val pathAndHash = if (modifiesResult != null && modifiesResult) {
            val oldTab = getOutputRoot()?.plus("/") + oldStep?.resultTablePath
            val newTab = oldStep?.resultPath + "/" + getResTableName(resultType) + "_" + Timestamp(System.currentTimeMillis()).time + ".txt"
            val newFile = Path(getOutputRoot()?.plus(newTab)!!)
            Path(oldTab).copyTo(newFile, overwrite = true)

            // remove old if exists
            if (oldTablePath != null) File(getOutputRoot()?.plus("/")?.plus(oldTablePath)).delete()

            Pair(newTab, Crc32HashComputations().computeFileHash(newFile.toFile()))
        } else {
            Pair(oldStep?.resultTablePath, oldStep?.resultTableHash)
        }

        return pathAndHash
    }

    private fun createResultDir(outputPath: String?): String {
        if (outputPath == null) throw RuntimeException("There is no output path defined.")
        val dir = File(outputPath)
        if (!dir.exists()) dir.mkdir()
        return outputPath
    }
}
