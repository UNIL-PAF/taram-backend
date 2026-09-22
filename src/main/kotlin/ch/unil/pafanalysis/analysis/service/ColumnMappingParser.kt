package ch.unil.pafanalysis.analysis.service

import ch.unil.pafanalysis.analysis.model.*
import ch.unil.pafanalysis.analysis.steps.CommonResult
import ch.unil.pafanalysis.analysis.steps.StepException
import ch.unil.pafanalysis.analysis.steps.initial_result.spectronaut.ParseSpectronautColNames
import ch.unil.pafanalysis.common.CheckTypes
import ch.unil.pafanalysis.results.model.ResultType
import org.springframework.stereotype.Service
import java.io.File
import java.util.*

@Service
class ColumnMappingParser {

    val customTypeMatch: List<Pair<Regex, ColType>> = listOf(Regex(".*OrganismId") to ColType.CHARACTER)

    val checkTypes = CheckTypes()

    fun parse(filePath: String?, resultPath: String?, resultType: ResultType): Pair<ColumnMapping, CommonResult> {
        val (columns, colTypes) = getColumns(filePath)
        return getColumnMapping(resultPath, columns, resultType, colTypes)
    }

    private fun getColumns(filePath: String?): Pair<List<String>, List<ColType>> {
        val reader = File(filePath).bufferedReader()
        val headerNames: List<String> = reader.readLine().split("\t")

        val headerTypes: List<ColType> =
            reader.readLines().fold(Collections.nCopies(headerNames.size, ColType.EMPTY)) { acc, r ->
                val c = r.split("\t")
                c.mapIndexed { i, s ->
                    if(s.isEmpty() && acc[i] == ColType.EMPTY){
                        ColType.EMPTY
                    }else if ((checkTypes.isNumerical(s) || s.isEmpty() || s == "Filtered") && (acc[i] == ColType.NUMBER || acc[i] == ColType.EMPTY)) {
                        ColType.NUMBER
                    } else ColType.CHARACTER
                }
            }.map{ a -> if(a == ColType.EMPTY) ColType.CHARACTER else a }

        val headerTypesWithCustom = headerNames.mapIndexed { i, s ->
            val typeMatch: Pair<Regex, ColType>? = customTypeMatch.find{ a -> a.first.matches(s)}
            typeMatch?.second ?: headerTypes[i]
        }

        return Pair(headerNames, headerTypesWithCustom)
    }

    private fun getColumnMapping(
        resultPath: String?,
        columns: List<String>?,
        type: ResultType,
        colTypes: List<ColType>?
    ): Pair<ColumnMapping, CommonResult> {
        return when (type) {
            ResultType.MaxQuant -> {
                val summaryFile = resultPath.plus("/summary.txt")
                if (! File(summaryFile).exists()) throw StepException("Could not find summary.txt in results directory.")
                getMaxQuantExperiments(columns, summaryFile, colTypes)
            }
            ResultType.Spectronaut -> getSpectronautExperiments(columns, colTypes)
            ResultType.FragPipe -> getFragPipeExperiments(columns, colTypes)
        }
    }

    data class ColumnsParsed(
        val expNames: Set<String> = emptySet(),
        val expFields: Set<String> = emptySet(),
        val expDetails: Map<String, ExpInfo> = emptyMap(),
        val headers: List<Header> = emptyList()
    )

    private fun getFragPipeExperiments(
        columns: List<String>?,
        colTypes: List<ColType>?
    ): Pair<ColumnMapping, CommonResult> {
        val cols = parseFragPipeColumns(columns, colTypes)

        if(cols.expNames.isEmpty()) throw StepException("Could not parse column names from FragPipe result.")

        val colMapping = ColumnMapping(
            experimentDetails = cols.expDetails,
            experimentNames = cols.expNames.toList(),
            intCol = if (cols.expFields.contains("Intensity")) "Intensity" else null
        )

        val commonResult = CommonResult(
            headers = cols.headers
        )
        return Pair(colMapping, commonResult)
    }


    private fun getSpectronautExperiments(
        columns: List<String>?,
        colTypes: List<ColType>?
    ): Pair<ColumnMapping, CommonResult> {
        val cols = parseSpectronautColumns(columns, colTypes)

        if(cols?.expNames?.isEmpty() == true) throw StepException("Could not parse column names from spectronaut result.")

        val colMapping = ColumnMapping(
            experimentDetails = cols?.expDetails,
            experimentNames = cols?.expNames?.toList(),
            intCol = if (cols?.expFields?.contains("Quantity") == true) "Quantity" else null
        )

        val commonResult = CommonResult(
            headers = cols?.headers
        )
        return Pair(colMapping, commonResult)
    }

    private fun findSameStart(subName: String, lastFound: Pair<String, List<String>?>?, name: String, cols: List<String>?): Pair<String, List<String>?>?{
        val matches = cols?.filter{it.startsWith(subName)}
        val nrMatches = matches?.size ?: 0
        val newPart = name.replace(subName, "").trimStart().split(Regex("\\s")).first()
        val newSubName = "$subName $newPart"
        val matchWithoutStart = matches?.mapNotNull{
            val a = it.replace(subName, "").trimStart()
            a.ifEmpty { null }
        }

        return if(nrMatches <= 1 || newPart.isEmpty()) {
                lastFound ?: Pair(subName, matchWithoutStart)
            }else {
                findSameStart(newSubName, Pair(subName, matchWithoutStart), name, cols)
            }
        }

    private fun parseFragPipeColumns(columnsOrig: List<String>?, colTypes: List<ColType>?):ColumnsParsed {
        val startMap = columnsOrig?.mapNotNull { c ->
            val first = c.split(Regex("\\s"))[0]
            findSameStart(first, null, c, columnsOrig)
        }?.toMap()

        val expAndFields = startMap?.filterValues { it?.isNotEmpty() == true }
            ?.entries
            ?.groupBy({ it.value }, { it.key })
            ?.filterValues { it.size > 1 }

        if(expAndFields == null || expAndFields.size != 1) throw StepException("Something went wrong while parsing the column headers.")
        val experiments: List<String> = expAndFields.values.first()
        val expFields = expAndFields.keys.first()

        return columnsOrig.foldIndexed(ColumnsParsed()) { i, acc, col ->
            val exp = experiments.find{exp -> col.startsWith(exp)}
            val expField = (expFields?.filter{exp -> col.endsWith(exp)}?.maxByOrNull { it.length } ?: "").replace(" ", ".")
            val colName = col.replace(" ", ".")

            val accWithExp = if (exp != null) {
            acc.copy(
                expNames = acc.expNames.plus(exp),
                expFields = acc.expFields.plus(expField),
                headers = acc.headers.plus(
                    Header(
                        name = colName,
                        idx = i,
                        type = colTypes?.get(i),
                        experiment = Experiment(name = exp, field = expField)
                    )
                ),
                expDetails = acc.expDetails.plus(
                    Pair(
                        exp,
                        ExpInfo(
                            isSelected = true,
                            name = exp,
                            originalName = exp
                        )
                    )
                )
            )} else acc.copy(headers = acc.headers.plus(Header(name = colName, idx = i, type = colTypes?.get(i))))
            accWithExp
        }
    }


    private fun parseSpectronautColumns(columnsOrig: List<String>?, colTypes: List<ColType>?):ColumnsParsed? {
        // Remove trailing " (Settings)"
        val columns = columnsOrig?.map{it.replace(Regex("\\s\\(Settings\\)$"), "")}
        val allEndings = columns?.map{c -> c.split(".").last()}

        val endingSizes = allEndings?.fold(emptyMap<String, Int>()){ a, v ->
            a + (v to (a[v]?.plus(1) ?: 1))
        }

        val matches =  if((endingSizes?.values?.maxOrNull() ?: 0) <= 1){
            parseSpectronautSingleCol(columns)
        }else{
            parseSpectronautMultiCols(columns, endingSizes)
        }

        return columns?.foldIndexed(ColumnsParsed()) { i, acc, s ->
            val matchResult = matches?.get(i)
            val colField = s.split(".").last()

            val accWithExp = if (matchResult != null) {
                acc.copy(
                    expNames = acc.expNames.plus(matchResult),
                    expFields = acc.expFields.plus(colField),
                    headers = acc.headers.plus(
                        Header(
                            name = "$matchResult.$colField",
                            idx = i,
                            type = colTypes?.get(i),
                            experiment = Experiment(name = matchResult, field = colField)
                        )
                    ),
                    expDetails = acc.expDetails.plus(
                        Pair(
                            matchResult,
                            ExpInfo(
                                isSelected = true,
                                name = matchResult,
                                originalName = s.replace(colField, "")
                            )
                        )
                    )
                )
            } else acc.copy(headers = acc.headers.plus(Header(name = s, idx = i, type = colTypes?.get(i))))
            accWithExp
        }

    }

    private fun parseSpectronautSingleCol(columns: List<String>?):List<String?>? {
        val selField = "Quantity"
        val fltCols = columns?.map{it.replace(Regex("^.+?_(?=([A-Za-z0-9]))"), "")}
        val selCols = fltCols?.find{it.matches(Regex(".+${selField}$"))}
            ?.replace(selField, "")

        if(selCols == null) return null

        return fltCols.map{ c ->
            val found = c.contains(selCols)
            if(found){
                c.replace(Regex("_\\d+min_.*"), "")
                    .replace(Regex("_DIA.*"), "")
                    .replace(Regex("^_"), "")
                    .replace(Regex("_d\\d+.*"), "")
                    .replace(Regex("_\\d+ul*"), "")
            }else null
        }
    }


    private fun parseSpectronautMultiCols(columns: List<String>?, endingSizes: Map<String, Int>?):List<String?>?  {
        val selField = endingSizes?.toList()?.maxByOrNull { it.second }!!.first
        val selCols = columns?.filter{it.matches(Regex(".+${selField}$"))}
        val (commonStart, commonEnd) = ParseSpectronautColNames.getCommonStartAndEnd(selCols, selField)
        val dynRegex = Regex("^.*?_${commonStart}(.+)${commonEnd}.+")

        val matches: List<String?>? = columns?.map{ s ->
            if(dynRegex.matches(s)){
                val myMatch = dynRegex.matchEntire(s)
                if(myMatch != null){
                    val a = myMatch.groupValues[1]
                    // remove all "min" and "DIA"
                    val b = a.replace(Regex("_\\d+min_.*"), "")
                    val c = b.replace(Regex("_DIA.*"), "")
                    val d = c.replace(Regex("^_"), "")
                    d
                } else null
            } else null
        }

        return matches


    }

    private fun getMaxQuantExperiments(
        columns: List<String>?,
        summaryTable: String,
        colTypes: List<ColType>?
    ): Pair<ColumnMapping, CommonResult> {
        val expsParsed = parseMaxQuantExperiments(summaryTable)

        // we want to first look for the longest expName, otherwise we might get wrong subsets..
        val sortedExpNames = expsParsed.expNames.toList().sortedByDescending { it.length }

        val cols = columns?.foldIndexed(expsParsed){ i, acc, col ->
            val expName: String? = sortedExpNames.find{ col.contains(it) }
            if(expName != null){
                val field = col.replace(expName, "").trim().replace(Regex("[^A-Za-z0-9]+"), ".").replace(Regex("^\\.*|\\.*\$"), "")
                val expFields = acc.expFields.plus(field)
                val headers = acc.headers.plus(Header(name = "$expName.$field", idx = i, type = colTypes?.get(i), experiment = Experiment(expName, field)))
                acc.copy(expFields = expFields, headers = headers)
            }else{
                val field = col.trim().replace(Regex("[^A-Za-z0-9]+"), ".").replace(Regex("^\\.*|\\.*\$"), "")
                acc.copy(headers = acc.headers.plus(Header(name = field, idx = i, type = colTypes?.get(i))))
            }

        }

        // sort experimentNames
        val oneField = cols?.expFields?.first()
        val selHeaders = cols?.headers?.filter{h -> h.experiment?.field == oneField}
        val expNames = selHeaders?.map{ h -> h.experiment?.name ?: throw StepException("Could find experiment name in [${h.name}].") }
        if(expNames?.size != cols?.expNames?.size) throw StepException("Could not find all experiment names in header [$oneField].")

        val colMapping = ColumnMapping(
            experimentDetails = cols?.expDetails,
            experimentNames = expNames, //cols?.expNames?.toList(),
            intCol = if (cols?.expFields?.contains("iBAQ") == true) "iBAQ" else null
        )

        val commonResult = CommonResult(
            headers = cols?.headers
        )
        return Pair(colMapping, commonResult)
    }

    private fun parseMaxQuantExperiments(summaryTable: String): ColumnsParsed{
        val lines: List<String> = File(summaryTable).bufferedReader().readLines()
        val headers: List<String> = lines[0].split("\t")
        val expIdx = headers.indexOf("Experiment")
        val fileIdx = headers.indexOf("Raw file")

        if(expIdx == -1) throw StepException("Column [Experiment] missing in summary.txt. Please define Experiments.")

        return lines.subList(1, lines.size - 1)
            .fold(ColumnsParsed()) { sum, el ->
                val l = el.split("\t")
                val expName = l[expIdx]
                val fileName = if(fileIdx > -1) l[fileIdx] else null
                val expInfo = ExpInfo(fileName = fileName, isSelected = true, name = expName, originalName = expName)
                sum.copy(expNames = sum.expNames.plus(expName), expDetails = sum.expDetails.plus(Pair(expName, expInfo)))
            }
    }
}