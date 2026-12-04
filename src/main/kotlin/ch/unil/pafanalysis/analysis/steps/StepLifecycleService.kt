package ch.unil.pafanalysis.analysis.steps

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.analysis.model.AnalysisStepParams
import ch.unil.pafanalysis.analysis.model.AnalysisStepStatus
import ch.unil.pafanalysis.analysis.model.AnalysisStepType
import ch.unil.pafanalysis.analysis.service.AnalysisStepRepository
import ch.unil.pafanalysis.common.Crc32HashComputations
import ch.unil.pafanalysis.results.model.ResultType
import org.springframework.stereotype.Service
import java.io.File
import java.time.LocalDateTime

/**
 * The life cycle shared by all analysis steps: creating the step, running it, storing its
 * hashes and re-running the following steps when the result changed.
 */
@Service
class StepLifecycleService(
    private val analysisStepRepository: AnalysisStepRepository,
    private val stepPaths: StepPaths,
    private val stepRunnerRegistry: StepRunnerRegistry
) {

    private val hashComp: Crc32HashComputations = Crc32HashComputations()

    fun runCommonStep(
        type: AnalysisStepType,
        version: String,
        oldStepId: Int? = null,
        modifiesResult: Boolean? = null,
        step: AnalysisStep? = null,
        params: String? = null,
    ): AnalysisStep? {
        val oldStep: AnalysisStep? = if (oldStepId != null) {
            analysisStepRepository.findById(oldStepId)
        } else {
            null
        }

        val currentStep = step ?: createEmptyAnalysisStep(oldStep, type, modifiesResult)

        try {
            val stepWithParams =
                if (params != null) currentStep?.copy(parameters = params) else currentStep
            val stepWithPath = stepPaths.setMainPaths(oldStep?.analysis, stepWithParams)
            val resultType = ResultType.fromValue(stepWithPath?.analysis?.result?.type)
            val resultTablePathAndHash =
                stepPaths.getResultTablePath(modifiesResult, oldStep, stepWithPath?.resultTablePath, resultType)

            val newStep =
                stepWithPath?.copy(
                    resultTablePath = resultTablePathAndHash.first,
                    resultTableHash = resultTablePathAndHash.second,
                    status = AnalysisStepStatus.RUNNING.value,
                    commonResult = oldStep?.commonResult,
                    imputationTablePath = oldStep?.imputationTablePath,
                    tableNr = if (stepWithPath.modifiesResult == true) {
                        oldStep?.tableNr?.plus(1)
                    } else oldStep?.tableNr,
                    version = version
                )
            return analysisStepRepository.saveAndFlush(newStep!!)
        } catch (e: Exception) {
            println("Error in runCommonStep ${currentStep?.id}")
            e.printStackTrace()
            return analysisStepRepository.saveAndFlush(
                currentStep!!.copy(
                    status = AnalysisStepStatus.ERROR.value,
                    error = e.message,
                    stepHash = Crc32HashComputations().getRandomHash()
                )
            )
        }
    }

    fun addStep(stepId: Int, stepParams: AnalysisStepParams): AnalysisStep? {
        return stepRunnerRegistry.getRunner(stepParams.type)?.run(stepId, params = stepParams.params)
    }

    fun tryToRun(runFun: () -> AnalysisStep?, step: AnalysisStep?): AnalysisStep? {
        try {
            val newStep = runFun()

            val stepBefore = analysisStepRepository.findById(newStep!!.beforeId!!)

            val newResultTableHash = hashComp.computeFileHash(File(stepPaths.getOutputRoot() + newStep.resultTablePath))
            val newParametersHash = paramToHash(newStep)

            val stepWithFileHash = newStep.copy(
                resultTableHash = newResultTableHash,
                parametersHash = newParametersHash
            )

            val newStepHash = computeStepHash(stepWithFileHash, stepBefore)

            val updatedStep =
                stepWithFileHash.copy(
                    status = AnalysisStepStatus.DONE.value,
                    stepHash = newStepHash,
                    copyDifference = getCopyDifference(stepWithFileHash),
                    nrProteinGroups = getNrProteinGroups(stepWithFileHash.resultTablePath)
                )
            analysisStepRepository.saveAndFlush(updatedStep)
            updateNextStep(updatedStep)
            return updatedStep
        } catch (e: Exception) {
            println("Error in asyncRun ${step?.id}")
            e.printStackTrace()
            val errorStep = step!!.copy(
                status = AnalysisStepStatus.ERROR.value,
                error = e.message?.take(255),
                stepHash = Crc32HashComputations().getRandomHash()
            )
            analysisStepRepository.saveAndFlush(
                errorStep
            )
            return errorStep
        }
    }

    fun updateNextStep(step: AnalysisStep) {
        if (step.nextId != null) {
            val nextStep = analysisStepRepository.findById(step.nextId)

            if (nextStep != null) {
                update(nextStep, step)
            }
        }
    }

    fun update(step: AnalysisStep, stepBefore: AnalysisStep) {
        val newHash = computeStepHash(step, stepBefore, stepBefore.resultTableHash)

        if (newHash != step.stepHash) {
            val runningStep = analysisStepRepository.saveAndFlush(step.copy(status = AnalysisStepStatus.RUNNING.value))

            try {
                stepRunnerRegistry.getRunner(runningStep.type)?.run(stepBefore.id!!, runningStep)
            } catch (e: Exception) {
                println("Error in update ${runningStep.id}")
                e.printStackTrace()
                analysisStepRepository.saveAndFlush(
                    runningStep.copy(
                        status = AnalysisStepStatus.ERROR.value,
                        error = e.message,
                        stepHash = Crc32HashComputations().getRandomHash()
                    )
                )
            }
        } else {
            analysisStepRepository.saveAndFlush(step.copy(status = AnalysisStepStatus.DONE.value))
            updateNextStep(step)
        }
    }

    fun computeStepHash(
        step: AnalysisStep?,
        stepBefore: AnalysisStep? = null,
        resultTableHash: Long? = null
    ): Long? {
        val paramsHash = (step?.parametersHash ?: 0).toString()
        val columnsMappingHash = step?.columnInfo?.columnMappingHash.toString()
        val resultTableHash = (resultTableHash ?: stepBefore?.resultTableHash).toString()
        val commonHash = (step?.commonResult ?: 0).toString()
        val combinedHashString = "$paramsHash:$columnsMappingHash:$resultTableHash:$commonHash"
        return hashComp.computeStringHash(combinedHashString)
    }

    private fun createEmptyAnalysisStep(
        oldStep: AnalysisStep?,
        type: AnalysisStepType,
        modifiesResult: Boolean? = null
    ): AnalysisStep? {
        val newStep = AnalysisStep(
            status = AnalysisStepStatus.RUNNING.value,
            type = type.value,
            analysis = oldStep?.analysis,
            commonResult = oldStep?.commonResult,
            lastModifDate = LocalDateTime.now(),
            beforeId = oldStep?.id,
            nextId = oldStep?.nextId,
            columnInfo = oldStep?.columnInfo,
            modifiesResult = modifiesResult
        )
        val insertedStep = analysisStepRepository.saveAndFlush(newStep)
        if (oldStep?.nextId != null) setNextStepBeforeId(oldStep.nextId, insertedStep.id)
        updateOldStep(oldStep, insertedStep.id)
        return insertedStep
    }

    private fun getCopyDifference(step: AnalysisStep?): String? {
        return if (step?.parametersHash != null && step.copyFromId != null) {
            val origStep = try { analysisStepRepository.findById(step.copyFromId) } catch (e: Exception) { null }
            if (origStep !== null && step.parametersHash != origStep.parametersHash) {
                stepRunnerRegistry.getRunner(step.type)?.getCopyDifference(step, origStep)
            } else null
        } else null
    }

    private fun paramToHash(step: AnalysisStep?): Long? {
        val runner = stepRunnerRegistry.findRunner(step?.type)
            ?: throw RuntimeException("Cannot parse parameters for type [${step?.type}]")
        return hashComp.computeStringHash(runner.getParameters(step).toString())
    }

    private fun getNrProteinGroups(resultTablePath: String?): Int? {
        val fileName = stepPaths.getOutputRoot() + resultTablePath
        return File(fileName).readLines().size - 1
    }

    private fun updateOldStep(oldStep: AnalysisStep?, newNextId: Int?) {
        val updatedOldStep = oldStep?.copy(nextId = newNextId)
        analysisStepRepository.saveAndFlush(updatedOldStep!!)
    }

    private fun setNextStepBeforeId(nextStepId: Int, currentStepId: Int?) {
        val nextStep = analysisStepRepository.findById(nextStepId)
        if (nextStep != null) {
            val newNextStep = nextStep.copy(beforeId = currentStepId)
            analysisStepRepository.saveAndFlush(newNextStep)
        }
    }
}
