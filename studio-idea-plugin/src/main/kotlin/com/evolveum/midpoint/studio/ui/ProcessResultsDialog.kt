package com.evolveum.midpoint.studio.ui

import com.evolveum.midpoint.schema.constants.ObjectTypes
import com.evolveum.midpoint.studio.impl.browse.ActionGenerator
import com.evolveum.midpoint.studio.impl.browse.AssignmentGenerator
import com.evolveum.midpoint.studio.impl.browse.ConnectorRefGenerator
import com.evolveum.midpoint.studio.impl.browse.ExpressionProfileArchetype
import com.evolveum.midpoint.studio.impl.browse.Generator
import com.evolveum.midpoint.studio.impl.browse.GeneratorOptions
import com.evolveum.midpoint.studio.impl.browse.ProcessResultsOptions
import com.evolveum.midpoint.studio.impl.browse.QueryGenerator
import com.evolveum.midpoint.studio.impl.browse.RefGenerator
import com.evolveum.midpoint.studio.impl.browse.TaskGenerator
import com.evolveum.midpoint.xml.ns._public.common.common_3.ObjectType
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.openapi.wm.IdeFocusManager
import com.intellij.ui.SimpleListCellRenderer
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.panel
import java.awt.event.ActionEvent
import javax.swing.Action
import javax.swing.JComponent

/**
 * Dialog with options for processing (generating/executing) objects selected in browse tool window.
 */
class ProcessResultsDialog(
    private val options: ProcessResultsOptions,
    private val query: String?,
    private val type: ObjectTypes?,
    private val selected: List<ObjectType>
) : DialogWrapper(false) {

    companion object {

        @JvmField
        val GENERATORS: List<Generator> = listOf(
            ActionGenerator(ActionGenerator.Action.RECOMPUTE),
            ActionGenerator(ActionGenerator.Action.ENABLE),
            ActionGenerator(ActionGenerator.Action.DISABLE),
            ActionGenerator(ActionGenerator.Action.DELETE),
            ActionGenerator(ActionGenerator.Action.MODIFY),
            ActionGenerator(ActionGenerator.Action.ASSIGN_TO_THIS),
            ActionGenerator(ActionGenerator.Action.ASSIGN_THIS),
            ActionGenerator(ActionGenerator.Action.EXECUTE_SCRIPT),
            ActionGenerator(ActionGenerator.Action.NOTIFY),
            ActionGenerator(ActionGenerator.Action.LOG),
            ActionGenerator(ActionGenerator.Action.TEST_RESOURCE),
            ActionGenerator(ActionGenerator.Action.VALIDATE),
            TaskGenerator(TaskGenerator.Action.RECOMPUTE),
            TaskGenerator(TaskGenerator.Action.DELETE),
            TaskGenerator(TaskGenerator.Action.MODIFY),
            TaskGenerator(TaskGenerator.Action.SHADOW_CHECK),
            QueryGenerator(),
            AssignmentGenerator(),
            RefGenerator("targetRef", ObjectTypes.OBJECT),
            RefGenerator("resourceRef", ObjectTypes.RESOURCE),
            RefGenerator("linkRef", ObjectTypes.SHADOW),
            ConnectorRefGenerator(),
            RefGenerator("parentOrgRef", ObjectTypes.ORG),
            RefGenerator("ownerRef", ObjectTypes.ORG)
        )

        const val GENERATE_EXIT_CODE = 1000
    }

    private lateinit var generate: ComboBox<Generator>
    private lateinit var execution: ComboBox<Execution>
    private lateinit var n: JBTextField
    private lateinit var archetype: ComboBox<ExpressionProfileArchetype>
    private lateinit var createSuspended: JBCheckBox
    private lateinit var raw: JBCheckBox
    private lateinit var dryRun: JBCheckBox
    private lateinit var symbolicReferences: JBCheckBox
    private lateinit var runtimeResolution: JBCheckBox

    init {
        title = "Process results"

        setOKButtonText("Execute")
        setOKButtonTooltip("Process results")

        init()
    }

    override fun createCenterPanel(): JComponent {
        val opts = options.options

        val executions = Execution.entries.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })

        // undefined stays first, the rest alphabetically
        val archetypes = ExpressionProfileArchetype.entries.sortedWith(
            compareBy<ExpressionProfileArchetype> { it != ExpressionProfileArchetype.UNDEFINED }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.key })

        return panel {
            row("Generate") {
                generate = comboBox(GENERATORS, SimpleListCellRenderer.create("") { it.label })
                    .align(AlignX.FILL)
                    .component
                generate.selectedItem = options.generator
            }
            row("Execution") {
                execution = comboBox(executions, SimpleListCellRenderer.create("") { it.key })
                    .resizableColumn()
                    .align(AlignX.FILL)
                    .component
                execution.selectedItem = options.execution

                n = textField()
                    .label("N=")
                    .columns(4)
                    .component
                n.text = opts.batchSize.toString()
                n.isEnabled = Execution.OID_BATCHES_BY_N == execution.selectedItem

                execution.addItemListener { n.isEnabled = Execution.OID_BATCHES_BY_N == execution.selectedItem }
            }
            row("Expression Profile") {
                archetype = comboBox(archetypes, SimpleListCellRenderer.create("") { it.key })
                    .align(AlignX.FILL)
                    .comment("The expression profile will be set using a built-in auxiliary archetype. Usable since midPoint 4.11.2")
                    .component
                archetype.selectedItem = opts.archetype
            }
            row {
                createSuspended = checkBox("Create tasks in suspended state").component
                createSuspended.isSelected = opts.isCreateSuspended
            }
            row {
                raw = checkBox("Execute in raw mode")
                    .comment("For selected actions only")
                    .component
                raw.isSelected = opts.isRaw
            }
            row {
                dryRun = checkBox("Execute in 'dry run' mode")
                    .comment("For selected actions only")
                    .component
                dryRun.isSelected = opts.isDryRun
            }
            row {
                symbolicReferences = checkBox("Use symbolic references").component
                symbolicReferences.isSelected = opts.isSymbolicReferences
            }
            row {
                runtimeResolution = checkBox("Runtime resolution").component
                runtimeResolution.isSelected = opts.isSymbolicReferencesRuntime
            }
        }
    }

    override fun createActions(): Array<Action> {
        return arrayOf(cancelAction, okAction, GenerateAction())
    }

    override fun doValidate(): ValidationInfo? {
        val opts = buildGeneratorOptions()

        if (opts.isBatchByOids && selected.isEmpty()) {
            return ValidationInfo("Batch by OIDs selected by selection is empty")
        }

        return null
    }

    fun buildOptions(): ProcessResultsOptions {
        val options = ProcessResultsOptions()
        options.options = buildGeneratorOptions()
        options.execution = execution.selectedItem as Execution?
        options.generator = generate.selectedItem as Generator?

        return options
    }

    private fun buildGeneratorOptions(): GeneratorOptions {
        val opts = GeneratorOptions()

        val batchSize = n.text.trim().toIntOrNull() ?: opts.batchSize

        opts.batchSize = batchSize
        opts.isCreateSuspended = createSuspended.isSelected
        opts.isDryRun = dryRun.isSelected
        opts.isRaw = raw.isSelected
        opts.isSymbolicReferences = symbolicReferences.isSelected
        opts.isSymbolicReferencesRuntime = runtimeResolution.isSelected
        opts.archetype = archetype.selectedItem as ExpressionProfileArchetype?

        when (execution.selectedItem as Execution? ?: Execution.OID_ONE_BATCH) {
            Execution.OID_ONE_BATCH -> {
                opts.isBatchByOids = true
                opts.batchSize = selected.size
            }

            Execution.OID_ONE_BY_ONE -> {
                opts.isBatchByOids = true
                opts.batchSize = 1
            }

            Execution.OID_BATCHES_BY_N -> {
                opts.isBatchByOids = true
                opts.batchSize = batchSize
            }

            Execution.ORIGINAL_QUERY -> {
                opts.isBatchUsingOriginalQuery = true
                opts.originalQuery = query
                opts.originalQueryTypes = listOf(type)
            }
        }

        return opts
    }

    fun isGenerate(): Boolean {
        return exitCode == GENERATE_EXIT_CODE
    }

    private inner class GenerateAction : DialogWrapperAction("Generate XML") {

        override fun doAction(e: ActionEvent) {
            val infoList = doValidateAll()
            if (infoList.isNotEmpty()) {
                val info = infoList[0]
                val component = info.component
                if (component != null && component.isVisible) {
                    IdeFocusManager.getInstance(null).requestFocus(component, true)
                }

                startTrackingValidation()
                if (infoList.any { !it.okEnabled }) {
                    return
                }
            }

            close(GENERATE_EXIT_CODE)
        }
    }
}
