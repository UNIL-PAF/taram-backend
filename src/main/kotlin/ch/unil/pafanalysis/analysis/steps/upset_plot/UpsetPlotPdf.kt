package ch.unil.pafanalysis.analysis.steps.upset_plot

import ch.unil.pafanalysis.analysis.model.AnalysisStep
import ch.unil.pafanalysis.common.EchartsServer
import ch.unil.pafanalysis.common.EchartsSize
import ch.unil.pafanalysis.pdf.PdfCommon
import com.itextpdf.kernel.pdf.PdfDocument
import com.itextpdf.layout.element.Div
import com.itextpdf.layout.element.Paragraph
import com.itextpdf.layout.element.Table
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service

@Service
class UpsetPlotPdf() : PdfCommon() {

    @Autowired
    private var echartsServer: EchartsServer? = null

    fun createPdf(step: AnalysisStep, pdf: PdfDocument, plotWidth: Float, stepNr: Int): Div {
        val params = gson.fromJson(step.parameters, UpsetPlotParams::class.java) ?: UpsetPlotParams()
        val res = gson.fromJson(step.results, UpsetPlotRes::class.java)
        val byGroup = params.setLevel != UpsetSetLevel.SAMPLE.value

        val description = "Number of proteins present in exactly the marked " + (if (byGroup) "groups" else "samples") + "."
        val div = Div()
        div.add(titleDiv("$stepNr. UpSet plot", plotWidth, description = description, link = "$stepNr-${step.type}"))

        val colTable = Table(1)
        colTable.setWidth(plotWidth)
        val paramsData: List<Pair<String, String>> = listOfNotNull(
            Pair("Sets:", if (byGroup) "Groups" else "Samples"),
            if (byGroup) Pair("Present if valid values in group ≥", (params.minNrValid ?: 1).toString()) else null,
            Pair("Imputed values:", if (params.ignoreImputed != false) "counted as missing" else "counted as valid"),
            // only mentioned when some intersections are hidden
            if ((res?.intersections?.size ?: 0) < (res?.nrIntersections ?: 0)) Pair("Intersections shown:", "${res?.intersections?.size ?: 0} of ${res?.nrIntersections}") else null,
        )
        val paramsDiv = Div()
        paramsDiv.add(getTwoRowTable(paramsData))
        colTable.addCell(getParamsCell(paramsDiv, plotWidth / 2, rightBorder = false))
        div.add(colTable)

        div.add(Paragraph(" "))
        // the SVG is converted at 96 dpi (1 px = 0.75 pt): the PDF page must be at least svgWidth * 0.75 points
        // wide, otherwise the right and lower parts of the plot are cut off
        val svgWidth = 900.0
        val svgHeight = 450.0
        val echartsSize = EchartsSize(svgWidth, svgHeight, plotWidth, plotWidth, pdfWidth = svgWidth * 0.75)
        div.add(echartsServer?.makeEchartsPlot(step, pdf, echartsSize))
        return div
    }
}
