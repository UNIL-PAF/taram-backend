package ch.unil.pafanalysis.analysis.steps

object StepNames {
    fun getName(type: String?): String {
        return when (type) {
            "boxplot" -> "Boxplot"
            "filter"->"Filter rows"
            "group-filter"->"Filter on valid"
            "imputation"->"Imputation"
            "initial-result"->"Initial result"
            "log-transformation"->"Log transformation"
            "normalization"->"Normalization"
            "order-columns"->"Order columns"
            "pca"->"PCA"
            "umap"->"UMAP"
            "upset-plot"->"UpSet plot"
            "remove-columns"->"Remove columns"
            "remove-imputed"->"Remove imputed"
            "rename-columns"->"Rename headers"
            "scatter-plot"->"Scatter plot"
            "summary-stat"->"Summary"
            "t-test"->"t-test"
            "volcano-plot"->"Volcano plot"
            "one-d-enrichment"->"1D Enrichment"
            "add-column"->"Add column"
            "correlation-table"->"Correlations"
            "limma"->"Limma"
            "stat-test"->"Statistical test"
            else -> throw Exception("Type [$type] doesnt exist.")
        }
    }
}