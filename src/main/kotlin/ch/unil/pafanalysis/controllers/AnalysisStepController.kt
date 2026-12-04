package ch.unil.pafanalysis.controllers

import ch.unil.pafanalysis.analysis.model.*
import ch.unil.pafanalysis.analysis.model.AnalysisStepType.*
import ch.unil.pafanalysis.analysis.service.*
import ch.unil.pafanalysis.analysis.steps.StepRunnerRegistry
import ch.unil.pafanalysis.analysis.steps.StepLifecycleService
import ch.unil.pafanalysis.analysis.steps.EchartsPlot
import ch.unil.pafanalysis.analysis.steps.initial_result.InitialResultRunner
import ch.unil.pafanalysis.analysis.steps.one_d_enrichment.FullEnrichmentTable
import ch.unil.pafanalysis.analysis.steps.one_d_enrichment.OneDEnrichmentRunner
import ch.unil.pafanalysis.analysis.steps.upset_plot.UpsetPlotRunner
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.io.FileSystemResource
import org.springframework.core.io.Resource
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.file.Files

@CrossOrigin(origins = ["http://localhost:3000", "http://taram-dev.dcsr.unil.ch", "http://taram.dcsr.unil.ch"], maxAge = 3600)
@RestController
// This means that this class is a Controller
@RequestMapping(path = ["/analysis-step"])
class AnalysisStepController {

    @Autowired
    private var analysisStepRepository: AnalysisStepRepository? = null

    @Autowired
    private var analysisStepService: AnalysisStepService? = null

    @Autowired
    private var asyncAnaysisStepService: AsyncAnalysisStepService? = null

    @Autowired
    private var initialResult: InitialResultRunner? = null

    @Autowired
    private var oneDEnrichmentRunner: OneDEnrichmentRunner? = null

    @Autowired
    private var upsetPlotRunner: UpsetPlotRunner? = null

    @Autowired
    private var stepRunnerRegistry: StepRunnerRegistry? = null

    @Autowired
    private var stepLifecycle: StepLifecycleService? = null

    @Autowired
    private var proteinTableService: ProteinTableService? = null

    @Autowired
    private var fullProtTableService: FullProteinTableService? = null

    @GetMapping(path = ["/protein-table/{stepId}"])
    fun getProteinTable(@PathVariable(value = "stepId") stepId: Int): ProteinTable? {
        val step = analysisStepRepository?.findById(stepId)
        return proteinTableService?.getProteinTable(step, stepRunnerRegistry?.getSelProts(step), step?.analysis?.result?.type)
    }

    @GetMapping(path = ["/results/{stepId}"])
    fun getResults(@PathVariable(value = "stepId") stepId: Int): String? {
        val step = analysisStepRepository?.findById(stepId)
        return stepRunnerRegistry?.getRunner(step?.type)?.getResult(step)
    }

    @GetMapping(path = ["/full-enrichment-table/{stepId}"])
    fun getFullEnrichmentTable(@PathVariable(value = "stepId") stepId: Int): FullEnrichmentTable? {
        val step = analysisStepRepository?.findById(stepId)
        return if(step?.type == ONE_D_ENRICHMENT.value){
            oneDEnrichmentRunner?.getFullEnrichmentTable(step)
        }else throw Exception("You cannot get an enrichment table from step [$stepId].")
    }

    @GetMapping(path = ["/full-protein-table/{stepId}"])
    fun getFullProteinTable(@PathVariable(value = "stepId") stepId: Int): FullProteinTable? {
        val step = analysisStepRepository?.findById(stepId)
        return fullProtTableService?.getTable(step)
    }

    @PostMapping(path = ["/add-to/{stepId}"])
    @ResponseBody
    fun addTo(@RequestBody stepParams: AnalysisStepParams, @PathVariable(value = "stepId") stepId: Int): String? {
        val step = analysisStepRepository?.findById(stepId)
        if(step?.nextId != null){
            val nextStep = analysisStepRepository?.findById(step.nextId)
            asyncAnaysisStepService?.setAllStepsStatus(nextStep, AnalysisStepStatus.IDLE)
        }
        return stepLifecycle?.addStep(stepId, stepParams)?.status
    }

    @PostMapping(path = ["/plot-options/{stepId}"])
    @ResponseBody
    fun plotOptions(@RequestBody echartsPlot: EchartsPlot, @PathVariable(value = "stepId") stepId: Int): String? {
        analysisStepService?.updatePlotOptions(stepId, echartsPlot)
        return "done"
    }

    @DeleteMapping(path = ["/{stepId}"])
    @ResponseBody
    fun deleteStep(@PathVariable(value = "stepId") stepId: Int): Int? {
        return analysisStepService?.deleteStep(stepId)
    }

    @DeleteMapping(path = ["/following/{stepId}"])
    @ResponseBody
    fun deleteFollowingSteps(@PathVariable(value = "stepId") stepId: Int): Int? {
        return analysisStepService?.deleteFollowingSteps(stepId)
    }

    @PostMapping(path = ["/switch-sel/{selId}/step-id/{stepId}"])
    @ResponseBody
    fun switchSel(
        @PathVariable(value = "selId") selId: String,
        @PathVariable(value = "stepId") stepId: Int
    ): String? {
        val step = analysisStepRepository?.findById(stepId)
        val selIds = stepRunnerRegistry?.getRunner(step?.type)?.switchSel(step, selId)
        return selIds?.joinToString(", ")
    }

    @PostMapping(path = ["/parameters/{stepId}"])
    @ResponseBody
    fun parameters(
        @RequestBody stepParams: String,
        @PathVariable(value = "stepId") stepId: Int,
        @RequestParam doNotRun: Boolean? = null,
    ): String? {
        val analysisStep = analysisStepRepository?.findById(stepId)

        if(doNotRun == true){
            // we don't have to recompute the parameter hash in this case
            analysisStepRepository?.saveAndFlush(analysisStep?.copy(parameters = stepParams)!!)
        }else{
            asyncAnaysisStepService?.setAllStepsStatus(analysisStep, AnalysisStepStatus.IDLE)

            try {
                if (analysisStep?.type == INITIAL_RESULT.value) {
                    initialResult?.updateColumnParams(analysisStep, stepParams)
                } else {
                    stepRunnerRegistry?.getRunner(analysisStep?.type)?.run(
                        analysisStep?.beforeId!!,
                        analysisStep,
                        stepParams
                    )
                }
            } catch (e: Exception) {
                e.printStackTrace()
                val errorStep = analysisStep?.copy(status = AnalysisStepStatus.ERROR.value, error = e.message)
                analysisStepRepository?.saveAndFlush(errorStep!!)
                errorStep
            }
        }

        return analysisStep?.status
    }

    @PostMapping(path = ["/comment/{stepId}"])
    @ResponseBody
    fun updateComment(
        @RequestBody comment: String,
        @PathVariable(value = "stepId") stepId: Int
    ): Boolean? {
        return analysisStepService?.updateComment(stepId, comment)
    }

    @DeleteMapping(path = ["/comment/{stepId}"])
    @ResponseBody
    fun deleteComment(@PathVariable(value = "stepId") stepId: Int): Boolean? {
        return analysisStepService?.updateComment(stepId, null)
    }

    @GetMapping(path = ["/table/{stepId}"])
    fun getTable(@PathVariable(value = "stepId") stepId: Int,
                 @RequestParam(value = "sel-cols") selCols: String? = null,
                 // UpSet plot: only the proteins of one intersection or of one set
                 @RequestParam(value = "upset-intersection") upsetIntersection: Int? = null,
                 @RequestParam(value = "upset-set") upsetSet: Int? = null): ResponseEntity<ByteArray>? {
        val selRows = if (upsetIntersection != null || upsetSet != null) {
            upsetPlotRunner?.getSelectedRows(analysisStepRepository?.findById(stepId), upsetIntersection, upsetSet)
        } else null
        val tableFile = analysisStepService?.getTable(stepId, selCols?.split(",")?.map { it.toInt() }, selRows)
        val inputStream: InputStream = FileInputStream(tableFile)
        val contents = inputStream.readAllBytes()

        val headers = HttpHeaders();
        headers.contentType = MediaType.TEXT_PLAIN;
        val filename = "output.txt";
        headers.setContentDispositionFormData(filename, filename);
        headers.cacheControl = "must-revalidate, post-check=0, pre-check=0";
        val response = ResponseEntity(contents, headers, HttpStatus.OK);
        return response;
    }

    @GetMapping(path = ["/result/{stepId}"])
    fun getResult(@PathVariable(value = "stepId") stepId: Int): ResponseEntity<ByteArray>? {
        val step = analysisStepRepository?.findById(stepId)
        val contents = stepRunnerRegistry?.getRunner(step?.type)?.getResultByteArray(step)

        val headers = HttpHeaders();
        headers.contentType = MediaType.TEXT_PLAIN;
        val filename = "output.txt";
        headers.setContentDispositionFormData(filename, filename);
        headers.cacheControl = "must-revalidate, post-check=0, pre-check=0";
        val response = ResponseEntity(contents, headers, HttpStatus.OK);
        return response;
    }

    @GetMapping(path = ["/zip/{stepId}"])
    fun getZip(
        @PathVariable(value = "stepId") stepId: Int,
        @RequestParam svg: Boolean? = null,
        @RequestParam png: Boolean? = null,
        @RequestParam html: Boolean? = null,
        @RequestParam zoom: Int? = null,
    ): ResponseEntity<ByteArray>? {
        var response: ResponseEntity<ByteArray>? = null
        try {
            val zipFile: String? = analysisStepService?.getZip(stepId, svg, png, html, zoom ?: 4)
            val inputStream: InputStream = FileInputStream(zipFile)
            val contents = inputStream.readAllBytes()
            inputStream.close()
            File(zipFile).delete()

            val headers = HttpHeaders();
            headers.contentType = MediaType.MULTIPART_MIXED;
            val filename = "output.zip";
            headers.setContentDispositionFormData(filename, filename);
            headers.cacheControl = "must-revalidate, post-check=0, pre-check=0";
            response = ResponseEntity(contents, headers, HttpStatus.OK);
        } catch (e: Exception) {
            e.printStackTrace()
        }

        return response;
    }


    @GetMapping("/generated-file/{stepId}")
    fun downloadHtml(@PathVariable(value = "stepId") stepId: Int): ResponseEntity<Resource> {
        val generatedFile = analysisStepService?.getGeneratedFile(stepId)
        return if(generatedFile != null){
            val resource = FileSystemResource(generatedFile)

            ResponseEntity.ok()
                .contentType(MediaType.TEXT_HTML)
                .body(resource)
        }else{
            ResponseEntity.notFound().build()
        }
    }
}