package com.linkwell.core.control

import com.linkwell.core.hub.HubJson
import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Agent cards (spec: _context/agent-cards.md): a message made of generic blocks, which its sender may replace by a newer `rev`. */
sealed interface Block {
  data class Text(val text: String, val markdown: Boolean) : Block
  data class Status(val state: String, val text: String) : Block
  data class Fields(val items: List<Pair<String, String>>) : Block
  data class Actions(val items: List<CardAction>) : Block
  /** [value] 0..100, null when unknown. */
  data class Progress(val value: Double?, val label: String) : Block
  data class Items(val items: List<Item>) : Block
  data class Table(val columns: List<String>, val rows: List<List<String>>) : Block
  data class Code(val text: String) : Block
  data class Form(val id: String, val submit: String, val data: JsonElement?, val inputs: List<Input>) : Block
  /** A block this app does not know or cannot read. */
  data class Unknown(val fallback: String) : Block

  data class Item(val title: String, val subtitle: String, val state: String?, val action: CardAction?)
  data class Option(val value: String, val label: String)
  data class Input(val id: String, val type: String, val label: String, val required: Boolean, val default: JsonElement?, val options: List<Option>)
}

data class CardConfirm(val title: String, val text: String, val ok: String, val cancel: String)
data class CardAction(
  val id: String, val label: String, val style: String, val data: JsonElement?, val confirm: CardConfirm?,
  val expiresAt: Instant?, val singleUse: Boolean, val disabled: Boolean,
) {
  val danger: Boolean get() = style == "danger"
}

object CardCodec {
  const val MAX_ID = 64
  const val MAX_BLOCKS = 20
  const val MAX_ACTIONS = 10
  const val MAX_ROWS = 100
  const val MAX_COLUMNS = 8

  /** [d] with `id` in front, so that a stored card is found by the start of its raw text ([rawStart]). */
  fun ordered(d: JsonObject): JsonObject = JsonObject(LinkedHashMap<String, JsonElement>().apply { d["id"]?.let { put("id", it) }; putAll(d) })

  /** How the stored raw text of the card [id] begins. */
  fun rawStart(id: String): String = """{"k":"card","d":{"id":""" + HubJson.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(id)) + ","

  fun card(d: JsonObject): Control.Card? {
    val id = d.str("id")?.takeIf { it.isNotBlank() && it.length <= MAX_ID } ?: return null
    val from = d["from"] as? JsonObject
    return Control.Card(
      id, (d["rev"] as? JsonPrimitive)?.intOrNull ?: 1, from?.str("name").orEmpty(), d.str("thread_title").orEmpty(), d.str("text").orEmpty(),
      d.objects("blocks").take(MAX_BLOCKS).map { runCatching { block(it) }.getOrNull() ?: Block.Unknown(it.str("fallback").orEmpty()) },
      time(d.str("expires_at")), d.str("say"),
    )
  }

  fun act(d: JsonObject): Control.Act? = Control.Act(
    d.str("id").orEmpty(), d.str("ref") ?: return null, (d["rev"] as? JsonPrimitive)?.intOrNull ?: 1,
    d.str("action_id") ?: d.str("form_id") ?: return null, d.str("label").orEmpty(), d.flag("danger"),
    (d["ts"] as? JsonPrimitive)?.longOrNull ?: 0,
  )

  /** A tap on [a] of [card]. `data` goes back exactly as it came. */
  fun actionData(id: String, card: Control.Card, a: CardAction, nowMs: Long): JsonObject = buildJsonObject {
    put("id", id); put("v", 1); put("ts", nowMs); put("type", "action"); put("ref", card.id); put("rev", card.rev)
    put("action_id", a.id); put("label", a.label); if (a.danger) put("danger", true); a.data?.let { put("data", it) }
  }

  fun formData(id: String, card: Control.Card, f: Block.Form, values: JsonObject, nowMs: Long): JsonObject = buildJsonObject {
    put("id", id); put("v", 1); put("ts", nowMs); put("type", "form"); put("ref", card.id); put("rev", card.rev)
    put("form_id", f.id); put("label", f.submit); put("values", values); f.data?.let { put("data", it) }
  }

  /** A typed value in the input's JSON type; null when nothing was given or it is not one. */
  fun value(input: Block.Input, raw: String): JsonElement? = when (input.type) {
    "toggle" -> JsonPrimitive(raw == "true")
    "number" -> raw.trim().let { it.toLongOrNull()?.let(::JsonPrimitive) ?: it.toDoubleOrNull()?.takeIf(Double::isFinite)?.let(::JsonPrimitive) }
    "date" -> raw.trim().takeIf { runCatching { java.time.LocalDate.parse(it) }.isSuccess }?.let(::JsonPrimitive)
    "multiselect" -> chosen(raw).takeIf { it.isNotEmpty() }?.let { JsonArray(it.map(::JsonPrimitive)) }
    else -> raw.takeIf { it.isNotBlank() }?.let(::JsonPrimitive)
  }

  /** What an input starts with, in the text form that [value] reads. */
  fun initial(input: Block.Input): String = when (val v = input.default) {
    is JsonArray -> joined(v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
    is JsonPrimitive -> v.contentOrNull.orEmpty()
    else -> ""
  }

  /** Several chosen options in one text; the separator cannot be typed. */
  fun chosen(raw: String): List<String> = if (raw.isEmpty()) emptyList() else raw.split('\u001F')
  fun joined(values: List<String>): String = values.joinToString("\u001F")

  private fun block(o: JsonObject): Block? = when (o.str("type")) {
    "text" -> o.str("text")?.let { Block.Text(it, o.str("format") == "markdown") }
    "status" -> o.str("text")?.let { Block.Status(o.str("state") ?: "info", it) }
    "fields" -> Block.Fields(o.objects("items").map { it.str("label").orEmpty() to it.str("value").orEmpty() })
    "actions" -> Block.Actions(o.objects("items").take(MAX_ACTIONS).mapNotNull(::action))
    "progress" -> Block.Progress((o["value"] as? JsonPrimitive)?.doubleOrNull?.takeIf(Double::isFinite)?.coerceIn(0.0, 100.0), o.str("label").orEmpty())
    "list" -> Block.Items(o.objects("items").take(MAX_ROWS).map { Block.Item(it.str("title").orEmpty(), it.str("subtitle").orEmpty(), it.str("state"), (it["action"] as? JsonObject)?.let(::action)) })
    "table" -> Block.Table(
      o.array("columns").take(MAX_COLUMNS).map(::cell),
      o.array("rows").take(MAX_ROWS).mapNotNull { r -> (r as? JsonArray)?.take(MAX_COLUMNS)?.map(::cell) },
    )
    "code" -> o.str("text")?.let(Block::Code)
    "form" -> o.str("id")?.let { id ->
      Block.Form(id, o.str("submit_label") ?: "Send", o["data"]?.takeIf { it !is JsonNull }, o.objects("inputs").mapNotNull(::input).distinctBy { it.id })
    }
    else -> null
  }

  private fun action(o: JsonObject): CardAction? = CardAction(
    o.str("id") ?: return null, o.str("label") ?: return null, o.str("style") ?: "default", o["data"]?.takeIf { it !is JsonNull },
    (o["confirm"] as? JsonObject)?.let { CardConfirm(it.str("title") ?: "Are you sure?", it.str("text").orEmpty(), it.str("ok") ?: "OK", it.str("cancel") ?: "Cancel") },
    time(o.str("expires_at")), o.flag("single_use"), o.flag("disabled"),
  )

  private fun input(o: JsonObject): Block.Input? = Block.Input(
    o.str("id") ?: return null, o.str("type") ?: "text", o.str("label") ?: o.str("id").orEmpty(), o.flag("required"), o["default"]?.takeIf { it !is JsonNull },
    o.objects("options").mapNotNull { x -> x.str("value")?.let { Block.Option(it, x.str("label") ?: it) } },
  )

  private fun time(s: String?): Instant? = s?.let { runCatching { Instant.parse(it) }.getOrNull() }
  private fun cell(e: JsonElement): String = if (e is JsonPrimitive) e.contentOrNull.orEmpty() else e.toString()
  private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
  private fun JsonObject.flag(k: String): Boolean = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false
  private fun JsonObject.array(k: String): List<JsonElement> = (this[k] as? JsonArray).orEmpty()
  private fun JsonObject.objects(k: String): List<JsonObject> = array(k).filterIsInstance<JsonObject>()
}
