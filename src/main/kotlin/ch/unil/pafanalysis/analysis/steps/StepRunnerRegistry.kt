package ch.unil.pafanalysis.analysis.steps

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import org.springframework.beans.factory.ObjectProvider
import org.springframework.stereotype.Service

/**
 * Finds the [CommonRunner] responsible for a step type.
 *
 * The runners are looked up on first use rather than injected at startup, so runners can
 * depend on services that use this registry without forming a circular bean reference.
 * A new step type only needs a runner bean with its own `type`; nothing here has to change.
 */
@Service
class StepRunnerRegistry(private val runnerProvider: ObjectProvider<CommonRunner>) {

    private val runnersByType: Map<String, CommonRunner> by lazy {
        val runners = runnerProvider.toList()
        val duplicates = runners.groupBy { it.type?.value }.filter { it.value.size > 1 }.keys
        if (duplicates.isNotEmpty()) throw IllegalStateException("Several runners are registered for step type(s) $duplicates.")
        runners.filter { it.type != null }.associateBy { it.type!!.value }
    }

    /** Returns the runner for [type], or throws a [StepException] if there is none. */
    fun getRunner(type: String?): CommonRunner? {
        return findRunner(type) ?: throw StepException("Analysis step [$type] not found.")
    }

    /** Returns the runner for [type], or null if there is none. */
    fun findRunner(type: String?): CommonRunner? {
        return if (type == null) null else runnersByType[type]
    }

    fun getSelProts(step: AnalysisStep?): List<Pair<String, String?>>? {
        return findRunner(step?.type)?.getSelProts(step)
    }
}
