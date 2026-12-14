package app.alamos.tools.contract

import app.alamos.agent.domain.agent.ToolField
import app.alamos.agent.domain.agent.ToolName
import app.alamos.agent.domain.agent.PageText
import app.alamos.agent.domain.command.Cause
import app.alamos.agent.domain.command.ClaudeSchema
import app.alamos.agent.domain.command.CommandTable
import app.alamos.agent.domain.command.Key
import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.RepairSchema
import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.json.SchemaWords as S
import app.alamos.agent.domain.orchestrator.CloudPlanWire
import app.alamos.agent.domain.orchestrator.TaskPresentation
import app.alamos.agent.domain.planner.read.AppResolver
import app.alamos.agent.domain.planner.read.ArgumentType
import app.alamos.agent.domain.planner.read.DefaultApps
import app.alamos.agent.domain.planner.read.DeviceReadTools
import app.alamos.agent.domain.planner.read.ReadSources
import app.alamos.agent.domain.planner.read.ReadTool
import app.alamos.agent.domain.planner.read.ReadToolLimits
import app.alamos.agent.domain.snapshot.notification.NotificationView
import app.alamos.agent.domain.snapshot.state.Region

private object Words {
    const val SCHEMA = "\$schema"
    const val ID = "\$id"
    const val DEFS = "\$defs"
    const val TITLE = "title"
    const val DESCRIPTION = "description"
    const val EXTENSION = "x-alamos"
    const val DIALECT = "https://json-schema.org/draft/2020-12/schema"
    const val FILE = "command-language.json"
    const val NAME = "AlamOS command language"
    const val TOOL_NAME = "name"
    const val MAX_LENGTH = "maxLength"
    const val MAX_ITEMS = "maxItems"
    const val MINIMUM = "minimum"
    const val MAXIMUM = "maximum"
    const val PATTERN = "pattern"
    const val SINGLE_LINE = "^[^\\r\\n]*\\S[^\\r\\n]*$"
    const val WIRE_VERSION = "wireVersion"
    const val LANGUAGE_VERSION = "languageVersion"
    const val CAUSES = "causes"
    const val WIRE = "wire"
    const val MEANING = "meaning"
    const val REPAIR_VERBS = "repairVerbs"
    const val TABLE = "table"
    const val READ_TOOLS = "readTools"
    const val PHONE_TOOLS = "phoneTools"
    const val INPUT_SCHEMA = "input_schema"
    const val PLAN = "plan"
    const val REPAIR_ANSWER = "repairAnswer"
    const val REF = "\$ref"
    const val PLAN_REF = "#/\$defs/plan"
}

private fun closed(properties: Map<String, Any?>, required: List<String> = properties.keys.toList()): Map<String, Any?> = linkedMapOf(
    S.TYPE to S.OBJECT,
    S.PROPERTIES to properties,
    S.REQUIRED to required,
    S.ADDITIONAL_PROPERTIES to false,
)

private fun line(limit: Int): Map<String, Any?> = linkedMapOf(S.TYPE to S.STRING, Words.MAX_LENGTH to limit, Words.PATTERN to Words.SINGLE_LINE)

private fun argument(type: ArgumentType, description: String): Map<String, Any?> = when (type) {
    ArgumentType.TEXT -> linkedMapOf(S.TYPE to S.STRING, Words.MAX_LENGTH to ReadToolLimits.ARGUMENT_TEXT_CHARACTERS)
    ArgumentType.WHOLE_NUMBER -> linkedMapOf(S.TYPE to S.INTEGER, Words.MINIMUM to 0)
    ArgumentType.TEXT_LIST -> linkedMapOf(
        S.TYPE to S.ARRAY,
        S.ITEMS to linkedMapOf(S.TYPE to S.STRING, Words.MAX_LENGTH to ReadToolLimits.ARGUMENT_TEXT_CHARACTERS),
        Words.MAX_ITEMS to ReadToolLimits.ARGUMENT_LIST_ITEMS,
    )
} + (Words.DESCRIPTION to description)

private fun readTool(tool: ReadTool): Map<String, Any?> = linkedMapOf(
    Words.TOOL_NAME to tool.name,
    Words.DESCRIPTION to tool.description,
    Words.INPUT_SCHEMA to closed(tool.arguments.associateTo(linkedMapOf()) { it.name to argument(it.type, it.description) }, emptyList()),
)

private fun readTools(): List<Map<String, Any?>> {
    val sources = ReadSources(
        region = { Region("", "") },
        notifications = { NotificationView(false, emptyList()) },
        foreground = { null },
        defaults = { DefaultApps(null, null, null, null) },
        location = { null },
        savedWifi = { emptyList() },
        accounts = { emptyList() },
    )
    val resolver = AppResolver({ emptyList() }, "")
    return (DeviceReadTools.all(sources).all + resolver.tool).map(::readTool)
}

private fun phoneTools(): List<Map<String, Any?>> = listOf(
    linkedMapOf(
        Words.TOOL_NAME to ToolName.START_TASK,
        Words.INPUT_SCHEMA to closed(linkedMapOf(
            ToolField.TITLE to line(TaskPresentation.TITLE_LIMIT),
            ToolField.DESCRIPTION to line(TaskPresentation.DESCRIPTION_LIMIT),
            ToolField.PLAN to linkedMapOf(Words.REF to Words.PLAN_REF),
        )),
    ),
    linkedMapOf(Words.TOOL_NAME to ToolName.STOP_TASK, Words.INPUT_SCHEMA to closed(emptyMap())),
    linkedMapOf(
        Words.TOOL_NAME to ToolName.BROWSER_OPEN,
        Words.INPUT_SCHEMA to closed(linkedMapOf(ToolField.URL to linkedMapOf(S.TYPE to S.STRING))),
    ),
    linkedMapOf(
        Words.TOOL_NAME to ToolName.BROWSER_FOLLOW,
        Words.INPUT_SCHEMA to closed(linkedMapOf(
            ToolField.LINK to linkedMapOf(S.TYPE to S.INTEGER, Words.MINIMUM to 1, Words.MAXIMUM to PageText.MAX_LINKS),
        )),
    ),
)

private fun wirePlan(version: Int): Map<String, Any?> {
    val schema = ClaudeSchema.plan(version)
    val properties = schema.getValue(S.PROPERTIES) as Map<*, *>
    val wireVersion = linkedMapOf<String, Any?>(S.TYPE to S.INTEGER, S.CONST to CloudPlanWire.VERSION)
    return schema + (S.PROPERTIES to properties.mapKeys { it.key as String }.mapValues { (key, value) -> if (key == Key.VERSION) wireVersion else value })
}

fun main() {
    val version = Language.LAST_VERSION
    val document = linkedMapOf(
        Words.SCHEMA to Words.DIALECT,
        Words.ID to Words.FILE,
        Words.TITLE to Words.NAME,
        Words.EXTENSION to linkedMapOf(
            Words.WIRE_VERSION to CloudPlanWire.VERSION,
            Words.LANGUAGE_VERSION to version,
            Words.CAUSES to Cause.forVersion(version).map { linkedMapOf(Words.WIRE to it.wire, Words.MEANING to it.meaning) },
            Words.REPAIR_VERBS to RepairSchema.guide(version),
            Words.READ_TOOLS to readTools(),
            Words.PHONE_TOOLS to phoneTools(),
            Words.TABLE to CommandTable.text(version),
        ),
        Words.DEFS to linkedMapOf(
            Words.PLAN to wirePlan(version),
            Words.REPAIR_ANSWER to RepairSchema.answer(version),
        ),
    )
    print(JsonText.write(document))
}
