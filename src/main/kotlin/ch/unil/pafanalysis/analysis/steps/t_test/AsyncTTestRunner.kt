package ch.unil.pafanalysis.analysis.steps.t_test

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.analysis.model.Header
import ch.unil.pafanalysis.common.ReadTableData
import ch.unil.pafanalysis.common.Table
import ch.unil.pafanalysis.common.WriteTableData
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Service
import ch.unil.pafanalysis.analysis.steps.StepLifecycleService
import ch.unil.pafanalysis.analysis.steps.StepPaths
import com.google.gson.Gson

@Service
class AsyncTTestRunner() {

    @Autowired
    private lateinit var stepLifecycle: StepLifecycleService

    @Autowired
    private lateinit var stepPaths: StepPaths

    private val gson = Gson()

    private val readTableData = ReadTableData()
    private val writeTableData = WriteTableData()

    @Autowired
    val tTestComputation: TTestComputation? = null

    @Async
    fun runAsync(oldStepId: Int, newStep: AnalysisStep?) {
        val funToRun: () -> AnalysisStep? = {
            val res = computeTTest(newStep)

            newStep?.copy(
                results = gson.toJson(res.tTest),
                commonResult = newStep.commonResult?.copy(headers = res.headers)
            )
        }
        stepLifecycle.tryToRun(funToRun, newStep)
    }

    data class TTestRes(val tTest: TTest?, val headers: List<Header>?)

    fun computeTTest(
        step: AnalysisStep?
    ): TTestRes {
        val outputRoot = stepPaths.getOutputRoot()
        val params = gson.fromJson(step?.parameters, TTestParams().javaClass)
        val table = readTableData.getTable(outputRoot + step?.resultTablePath, step?.commonResult?.headers)
        val (resTable, headers, tTestRes) = tTestComputation?.run(table, params, step)!!
        writeTableData.write(outputRoot + step?.resultTablePath!!, resTable!!)
        return TTestRes(tTestRes, headers)
    }
}