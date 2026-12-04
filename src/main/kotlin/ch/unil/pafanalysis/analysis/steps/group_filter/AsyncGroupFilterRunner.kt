package ch.unil.pafanalysis.analysis.steps.group_filter

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.common.ReadTableData
import ch.unil.pafanalysis.common.WriteTableData
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Service
import ch.unil.pafanalysis.analysis.steps.StepLifecycleService
import ch.unil.pafanalysis.analysis.steps.StepPaths
import com.google.gson.Gson

@Service
class AsyncGroupFilterRunner() {

    @Autowired
    private lateinit var stepLifecycle: StepLifecycleService

    @Autowired
    private lateinit var stepPaths: StepPaths

    private val gson = Gson()

    private val readTableData = ReadTableData()
    private val writeTableData = WriteTableData()

    @Autowired
    val fixFilterRunner: FixGroupFilterComputation? = null

    @Async
    fun runAsync(oldStepId: Int, newStep: AnalysisStep?) {
        val funToRun: () -> AnalysisStep? = {
            val filterRes = filterTable(newStep)
            newStep?.copy(
                results = gson.toJson(filterRes),
            )
        }
        stepLifecycle.tryToRun(funToRun, newStep)
    }

    fun filterTable(
        step: AnalysisStep?
    ): GroupFilter {
        val outputRoot = stepPaths.getOutputRoot()
        val params = gson.fromJson(step?.parameters, GroupFilterParams().javaClass)
        val table = readTableData.getTable(outputRoot + step?.resultTablePath, step?.commonResult?.headers)
        val fltTable = fixFilterRunner?.run(table, params, step?.columnInfo)
        val fltSize = fltTable?.cols?.get(0)?.size
        val nrRowsRemoved = table.cols?.get(0)?.size?.minus(fltSize ?: 0)
        writeTableData?.write(outputRoot + step?.resultTablePath!!, fltTable!!)
        return GroupFilter(fltSize, nrRowsRemoved)
    }

}