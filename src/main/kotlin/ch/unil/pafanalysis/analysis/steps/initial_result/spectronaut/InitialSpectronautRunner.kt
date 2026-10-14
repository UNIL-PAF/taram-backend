package ch.unil.pafanalysis.analysis.steps.initial_result.spectronaut

import ch.unil.pafanalysis.analysis.model.ColumnInfo
import ch.unil.pafanalysis.analysis.model.ExpInfo
import ch.unil.pafanalysis.analysis.steps.initial_result.InitialResult
import ch.unil.pafanalysis.common.Table
import org.apache.commons.io.filefilter.WildcardFileFilter
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.io.File
import java.io.FileFilter

@Service
class InitialSpectronautRunner() {

    @Autowired
    private val parser: ParseSpectronautSetup? = null

    fun matchSpectronautGroups(columnInfo: ColumnInfo?, spectronautSetup: SpectronautSetup): ColumnInfo? {
        val newExpDetails = columnInfo?.columnMapping?.experimentNames?.fold(emptyMap<String, ExpInfo>()){ acc, expName ->

            val matched = spectronautSetup.runs?.filter{ it.name?.contains(expName) == true }

            val condition = if(matched?.size == 1) {
                matched[0].condition
            } else if(!matched.isNullOrEmpty() && matched.all{!it.name.isNullOrEmpty()}){
                val (commonStart, commonEnd) = ParseSpectronautColNames.getCommonStartAndEnd(matched.map{it.name!!} )
                matched.find{a -> a.name?.matches(Regex(".*$commonStart$commonEnd.*")) ?: false }?.condition
            } else null

            val newEntry = columnInfo.columnMapping.experimentDetails?.get(expName)?.copy(group = condition)
            acc.plus(Pair(expName, newEntry!!))
        }
        val groupsOrdered = spectronautSetup.runs?.mapNotNull { it.condition }?.distinct()?.sorted()
        val newColMapping = columnInfo?.columnMapping?.copy(experimentDetails = newExpDetails, groupsOrdered = groupsOrdered)
        return columnInfo?.copy(columnMapping = newColMapping)
    }

    fun createInitialSpectronautResult(
        spectronautPath: String?,
        resFile: String?,
        table: Table?
    ): InitialResult {
        val spectronautSetup = parseSetupFile(spectronautPath, resFile)

        return InitialResult(
            fastaFiles = spectronautSetup?.proteinDBs?.map{it.fileName ?: ""},
            softwareVersion = spectronautSetup?.softwareVersion,
            spectronautSetup = spectronautSetup
        )
    }

    private fun parseSetupFile(spectronautPath: String?, resFile: String?): SpectronautSetup? {
        val setupFile = findSetupFile(spectronautPath, resFile)
        return if(setupFile != null) parser?.parseSetup(setupFile) else null
    }

    // there might be several setup files: take the one with the same name as the selected result file
    // (e.g. "X_Report_NO-NORM.tsv" -> "X_Report_NO-NORM.setup.txt"), otherwise the closest match
    fun findSetupFile(spectronautPath: String?, resFile: String?): File? {
        val setupSuffix = ".setup.txt"
        val fileFilter: FileFilter = WildcardFileFilter("*$setupSuffix")
        val files = File(spectronautPath).listFiles(fileFilter)?.toList() ?: emptyList()
        if(files.size <= 1 || resFile == null) return files.firstOrNull()

        val resBaseName = File(resFile).nameWithoutExtension
        return files.find { it.name.removeSuffix(setupSuffix) == resBaseName }
            ?: files.maxByOrNull { it.name.removeSuffix(setupSuffix).commonPrefixWith(resBaseName).length }
    }

}
