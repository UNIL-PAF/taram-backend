package ch.unil.pafanalysis.common

import ch.unil.pafanalysis.analysis.model.*
import ch.unil.pafanalysis.results.model.ResultType
import java.io.BufferedReader
import java.io.FileReader

class ReadTableData {

    fun getListOfInts(
        expInfoList: List<ExpInfo?>?,
        analysisStep: AnalysisStep?,
        outputRoot: String?,
        intColumn: String? = null
    ): List<Pair<String, List<Double>>> {
        val myIntCol = intColumn ?: analysisStep?.columnInfo?.columnMapping?.intCol

        val intColumnNames = expInfoList?.map { exp ->
            if (analysisStep?.analysis?.result?.type == ResultType.MaxQuant.value) {
                myIntCol + " " + exp?.originalName
            } else exp?.originalName + myIntCol
        }

        val filterTerms: List<String>? = if (analysisStep?.analysis?.result?.type == ResultType.Spectronaut.value) {
            listOf("Filtered")
        } else null

        val columnInts: List<List<Double>> = ReadTableData().getColumnNumbers(
            outputRoot?.plus(analysisStep?.resultTablePath),
            intColumnNames!!,
            filterTerms
        )

        return columnInts.mapIndexed { i, ints -> Pair(expInfoList[i]!!.name!!, ints) }
    }

    private fun getColumnNumbers(
        resultTablePath: String?,
        selColumns: List<String>,
        nanStrings: List<String>? = null
    ): List<List<Double>> {
        return openReader(resultTablePath).use { reader ->
            // the first line is the header
            val header = reader.readLine().split(SEP)
            val selIdx = header.indices.filter { selColumns.contains(header[it]) }
            val cols = selIdx.map { ArrayList<Double>() }

            reader.forEachLine { l ->
                val row = l.split(SEP)
                selIdx.forEachIndexed { k, i ->
                    val c = row[i]
                    cols[k].add(if (nanStrings != null && nanStrings.contains(c)) Double.NaN else c.toDouble())
                }
            }
            cols
        }
    }

    fun getRows(resultTablePath: String?, headers: List<Header>?): List<List<Any>>? {
        return openReader(resultTablePath).use { reader ->
            // ignore the first line, it is the header
            reader.readLine()

            val rows = ArrayList<List<Any>>()
            reader.forEachLine { l ->
                rows.add(l.split(SEP).mapIndexed { i, c ->
                    if (headers?.get(i)?.type == ColType.NUMBER) parseNumber(c) else c
                })
            }
            rows
        }
    }

    fun getTableWithoutHeaders(resultTablePath: String?): Table? {
        return openReader(resultTablePath).use { reader ->
            val headerNames = reader.readLine().split(SEP)
            // type is null as long as we only saw empty values
            val types = arrayOfNulls<ColType>(headerNames.size)
            val cols: List<ArrayList<String>> = headerNames.map { ArrayList<String>() }

            reader.forEachLine { l ->
                val row = l.split(SEP)
                if (row.size != headerNames.size) throw IndexOutOfBoundsException("Row has ${row.size} columns, header has ${headerNames.size}.")

                for (i in types.indices) {
                    val c = row[i]
                    // once a column is CHARACTER it stays CHARACTER
                    if (c.isNotEmpty() && types[i] != ColType.CHARACTER) {
                        types[i] = if (isNumber(c)) ColType.NUMBER else ColType.CHARACTER
                    }
                }
                row.forEachIndexed { i, c -> cols[i].add(c) }
            }

            val headers = headerNames.mapIndexed { i, h -> Header(name = h, idx = i, type = types[i]) }
            val mappedCols: List<List<Any>> = cols.mapIndexed { i, col ->
                if (headers[i].type == ColType.NUMBER) col.map { parseNumber(it) } else col
            }
            Table(cols = mappedCols, headers = headers)
        }
    }

    fun getTable(resultTablePath: String?, headers: List<Header>?): Table {
        val isNumber = headers!!.map { it.type == ColType.NUMBER }

        val cols: List<List<Any>> = openReader(resultTablePath).use { reader ->
            // ignore the first line, it is the header
            reader.readLine()

            var cols: List<ArrayList<Any>> = headers.map { ArrayList<Any>() }
            reader.forEachLine { l ->
                val row = l.split(SEP)
                if (row.size > cols.size) throw IndexOutOfBoundsException("Row has ${row.size} columns, expected ${cols.size}.")
                // a shorter row drops the remaining columns
                if (row.size < cols.size) cols = cols.subList(0, row.size)
                row.forEachIndexed { i, c ->
                    cols[i].add(if (isNumber[i]) parseNumber(c) else c)
                }
            }
            cols
        }
        return Table(headers, cols)
    }

    fun getDoubleMatrix(table: Table?, field: String?, expDetails: Map<String, ExpInfo>? = null, group: String? = null): Pair<List<Header>, List<List<Double>>> {
        val headers = table?.headers?.filter { it.experiment?.field == field && (group == null || expDetails?.get(it.experiment?.name)?.group == group) && (expDetails == null || expDetails.get(it.experiment?.name) !== null)}
        // ignore experiments that are deactivated.
        val fltHeaders = if(headers?.any{expDetails?.get(it.experiment?.name)?.group != null} == true) headers.filter{expDetails?.get(it.experiment?.name)?.group != null} else headers
        if(fltHeaders.isNullOrEmpty()) throw Exception("No entries for [$field] found.")
        if(! fltHeaders.all{it.type == ColType.NUMBER}) throw Exception("Entries for [$field] are not numerical.")
        return Pair(fltHeaders, fltHeaders.map{ h -> table?.cols!![h.idx].map { it as? Double ?: Double.NaN }})
    }

    fun getDoubleMatrix(table: Table?, headers: List<Header>): List<List<Double>> {
        if(headers.isEmpty()) throw Exception("No headers...")
        if(! headers.all{it.type == ColType.NUMBER}) throw Exception("All headers have to be numerical.")
        return headers.map{ h -> table!!.cols!![h.idx].map { it as? Double ?: Double.NaN }}
    }

    fun getDoubleMatrixByRow(table: Table?, headers: List<Header>): List<List<Double>> {
        val matrix = getDoubleMatrix(table, headers)
        return transpose(matrix)
    }

    fun getStringMatrix(table: Table?, headers: List<Header>): List<List<String>> {
        if(headers.isEmpty()) throw Exception("No headers...")
        if(! headers.all{it.type == ColType.CHARACTER}) throw Exception("All headers have to be characters.")
        return headers.map{ h -> table!!.cols!![h.idx].map { it as? String ?: "" }}
    }

    fun getStringMatrixByRow(table: Table?, headers: List<Header>): List<List<String>> {
        val matrix = getStringMatrix(table, headers)
        return transpose(matrix)
    }

    fun getDoubleMatrixByRow(table: Table?, field: String?, expDetails: Map<String, ExpInfo>?, group: String? = null): Pair<List<Header>, List<List<Double>>> {
        val matrix = getDoubleMatrix(table, field, expDetails, group)
        return Pair(matrix.first, transpose(matrix.second))
    }

    fun getDoubleColumn(table: Table?, headerName: String): List<Double>? {
        val header = table?.headers?.find { it.name == headerName } ?: return null
        return getDoubleColumn(table, header)
    }

    fun getDoubleColumn(table: Table?, headerIdx: Int): List<Double>? {
        val header = table?.headers?.find { it.idx == headerIdx } ?: return null
        return getDoubleColumn(table, header)
    }

    private fun getDoubleColumn(table: Table?, header: Header): List<Double>? {
        if(header.type != ColType.NUMBER) throw Exception("Cannot extract double from non-numeric column.")
        return table?.cols?.get(header.idx)?.map { it as? Double ?: Double.NaN }
    }

    fun getStringColumn(table: Table?, headerName: String): List<String>? {
        val header = table?.headers?.find { it.name == headerName } ?: return null
        if(header.type != ColType.CHARACTER) throw Exception("Cannot extract string from non-character column.")
        return table.cols?.get(header.idx)?.map { it as? String ?: "" }
    }

    fun getStringColumn(table: Table?, headerIdx: Int): List<String>? {
        val header = table?.headers?.find { it.idx == headerIdx } ?: return null
        if(header.type != ColType.CHARACTER) throw Exception("Cannot extract string from non-character column.")
        return table.cols?.get(header.idx)?.map { it as? String ?: "" }
    }

    private fun <T> transpose(matrix: List<List<T>>): List<List<T>> {
        return (0 until matrix[0].size).map { i -> matrix.map { it[i] } }
    }

    private fun openReader(path: String?): BufferedReader {
        return BufferedReader(FileReader(path), 1 shl 16)
    }

    private fun parseNumber(c: String): Double {
        return if (c.isNotEmpty() && c != "Filtered") c.toDouble() else Double.NaN
    }

    // same result as "toDoubleOrNull() != null", which is slow since it validates the string with a regex
    private fun isNumber(c: String): Boolean {
        return try {
            java.lang.Double.parseDouble(c)
            true
        } catch (e: NumberFormatException) {
            false
        }
    }

    companion object {
        private const val SEP = "\t"
    }

}
