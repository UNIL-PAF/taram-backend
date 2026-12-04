package ch.unil.pafanalysis.analysis.steps.umap

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.common.ReadTableData
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Service
import ch.unil.pafanalysis.analysis.steps.StepLifecycleService
import ch.unil.pafanalysis.analysis.steps.StepPaths
import com.google.gson.Gson

@Service
class AsyncUmapRunner() {

    @Autowired
    private lateinit var stepLifecycle: StepLifecycleService

    @Autowired
    private lateinit var stepPaths: StepPaths

    private val gson = Gson()

    @Autowired
    private val umapComputation: UmapComputation? = null

    private val readTableData = ReadTableData()

    @Async
    fun runAsync(oldStepId: Int, newStep: AnalysisStep?) {
        val funToRun: () -> AnalysisStep? = {
            val pcaRes = createPcaObj(newStep)
            newStep?.copy(
                results = gson.toJson(pcaRes),
            )
        }
        stepLifecycle.tryToRun(funToRun, newStep)
    }

    private fun createPcaObj(analysisStep: AnalysisStep?): UmapRes? {
        val params = gson.fromJson(analysisStep?.parameters, UmapParams().javaClass)

        val table = readTableData.getTable(
            stepPaths.getOutputRoot().plus(analysisStep?.resultTablePath),
            analysisStep?.commonResult?.headers
        )
        return umapComputation?.run(table, params, analysisStep)
    }

}