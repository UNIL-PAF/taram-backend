package ch.unil.pafanalysis.analysis.steps.group_filter

import ch.unil.pafanalysis.analysis.model.ColumnInfo
import ch.unil.pafanalysis.analysis.service.ColumnMappingParser
import ch.unil.pafanalysis.common.ReadTableData
import ch.unil.pafanalysis.common.Table
import ch.unil.pafanalysis.results.model.ResultType
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest


@SpringBootTest
class FixFilterRunnerTests {

    @Autowired
    private val runner: FixGroupFilterComputation? = null

    @Autowired
    val colParser: ColumnMappingParser? = null

    private val readTableData = ReadTableData()

    private var table: Table? = null
    private var colInfoWithoutGroups: ColumnInfo? = null
    private var colInfo: ColumnInfo? = null

    @BeforeEach
    fun init() {
        val resPath = "./src/test/resources/results/maxquant/Grepper-13695-710/"
        val filePath = resPath + "proteinGroups.txt"
        val (mqMapping, commonRes) = colParser!!.parse(filePath, resPath, ResultType.MaxQuant)
        table = readTableData.getTable(filePath, commonRes.headers)

        val mqMappingWithGroups = mqMapping.copy(experimentDetails = mqMapping.experimentDetails?.mapValues { (k, v) ->
            if (v.name?.contains("WT") == true) v.copy(group = "WT")
            else v.copy(group = "KO")
        })

        colInfoWithoutGroups = ColumnInfo(columnMapping = mqMapping, columnMappingHash = null)
        colInfo = ColumnInfo(columnMapping = mqMappingWithGroups, columnMappingHash = null)
    }

    @Test
    fun checkUndefinedGroupException() {
        val params = GroupFilterParams(8, FilterInGroup.ONE_GROUP.value, "Intensity")

        val exception: Exception = assertThrows { runner?.run(table, params, colInfoWithoutGroups) }
        val expectedMessage = "Please specify your groups in the Analysis parameters."
        val actualMessage = exception.message

        assert(actualMessage!!.contains(expectedMessage))
    }

    @Test
    fun checkOneGroup() {
        val params = GroupFilterParams(5, FilterInGroup.ONE_GROUP.value, "LFQ.intensity", zeroIsInvalid = true)
        val resTable = runner?.run(table, params, colInfo)
        assert(table!!.cols?.get(0)?.size == 5535)
        assert(resTable!!.cols?.get(0)?.size == 5074)
    }

    @Test
    fun checkAllGroups() {
        val params = GroupFilterParams(5, FilterInGroup.ALL_GROUPS.value, "LFQ.intensity", zeroIsInvalid = true)
        val resTable = runner?.run(table, params, colInfo)
        assert(table!!.cols?.get(0)?.size == 5535)
        assert(resTable!!.cols?.get(0)?.size == 4761)
    }

    @Test
    fun checkExcludedGroup() {
        val allParams = GroupFilterParams(5, FilterInGroup.ALL_GROUPS.value, "LFQ.intensity", zeroIsInvalid = true, excludedGroups = listOf("KO"))
        val oneParams = allParams.copy(filterInGroup = FilterInGroup.ONE_GROUP.value)
        val allRes = runner?.run(table, allParams, colInfo)
        val oneRes = runner?.run(table, oneParams, colInfo)
        // with a single remaining group, "each group" and "at least one group" are equivalent
        assert(allRes!!.cols?.get(0)?.size == oneRes!!.cols?.get(0)?.size)
        // ignoring KO can only keep more rows than requiring both groups
        assert(allRes.cols?.get(0)?.size!! >= 4761)
    }

    @Test
    fun checkAllGroupsExcludedException() {
        val params = GroupFilterParams(5, FilterInGroup.ONE_GROUP.value, "LFQ.intensity", zeroIsInvalid = true, excludedGroups = listOf("KO", "WT"))
        val exception: Exception = assertThrows { runner?.run(table, params, colInfo) }
        assert(exception.message!!.contains("At least one group has to be selected."))
    }

}
