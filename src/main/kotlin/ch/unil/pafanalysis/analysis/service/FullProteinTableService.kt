package ch.unil.pafanalysis.analysis.service

import ch.unil.pafanalysis.analysis.model.*
import ch.unil.pafanalysis.analysis.steps.StepPaths
import ch.unil.pafanalysis.common.ReadTableData
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service

@Service
class FullProteinTableService {

    val readTable = ReadTableData()

    @Autowired
    private var stepPaths: StepPaths? = null

    fun getTable(step: AnalysisStep?): FullProteinTable {
        val tableRows = readTable.getRows(stepPaths?.getOutputRoot() + step?.resultTablePath, step?.commonResult?.headers)
        val protRows = tableRows?.mapIndexed{i, row -> FullProtRow(key = i, cols = row)}
        return FullProteinTable(rows = protRows, headers = step?.commonResult?.headers, stepId = step?.id)
    }

}