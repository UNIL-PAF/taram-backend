package ch.unil.pafanalysis.analysis.steps.upset_plot

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.analysis.steps.StepLifecycleService
import ch.unil.pafanalysis.analysis.steps.StepPaths
import ch.unil.pafanalysis.common.ReadTableData
import com.google.gson.Gson
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Service

@Service
class AsyncUpsetPlotRunner() {

    @Autowired
    private lateinit var stepLifecycle: StepLifecycleService

    @Autowired
    private lateinit var stepPaths: StepPaths

    @Autowired
    private lateinit var upsetPlotComputation: UpsetPlotComputation

    private val gson = Gson()
    private val readTableData = ReadTableData()

    @Async
    fun runAsync(oldStepId: Int, newStep: AnalysisStep?) {
        val funToRun: () -> AnalysisStep? = {
            val params = gson.fromJson(newStep?.parameters, UpsetPlotParams().javaClass) ?: UpsetPlotParams()
            val table = readTableData.getTable(
                stepPaths.getOutputRoot().plus(newStep?.resultTablePath),
                newStep?.commonResult?.headers
            )
            val res = upsetPlotComputation.run(table, params, newStep)
            newStep?.copy(results = gson.toJson(res))
        }
        stepLifecycle.tryToRun(funToRun, newStep)
    }
}
