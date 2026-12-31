package com.linkwell.core.control

import com.linkwell.core.hub.HubJson
import com.linkwell.core.protocol.Envelope
import java.util.UUID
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

/**
 * Device control protocol v1 (spec: _context/device-control-protocol.md): a phone controls a script
 * through structured messages. Everything lives in the envelope's `d` object. Pure and unit tested.
 * Unknown kinds or fields are ignored, never an error.
 */
object ControlKind {
  const val HELLO = "hello"
  const val REPLY = "reply"
  const val CONFIRM = "confirm"
  const val MENU = "menu"
  const val FORM = "form"
  const val JOB = "job"
  const val CMD = "cmd"
  const val TAP = "tap"
  /** An agent's card of generic blocks, and what this phone did on one ([CardCodec]). */
  const val CARD = "card"
  const val ACT = "act"
  val all = setOf(HELLO, REPLY, CONFIRM, MENU, FORM, JOB, CMD, TAP, CARD, ACT)
  fun isControl(kind: String) = kind in all
}

data class Arg(val name: String, val type: String, val required: Boolean, val label: String, val choices: List<String>)
data class Cap(val name: String, val label: String, val args: List<Arg>, val danger: Boolean, val heavy: Boolean, val needsAuth: Boolean, val group: String?) {
  /** Needs the phone's lock screen / fingerprint before it is sent. */
  val gated: Boolean get() = danger || needsAuth
}
data class Button(val label: String, val cmd: String, val args: JsonObject?)

sealed interface Control {
  data class Hello(val v: Int, val name: String, val capsRev: String?, val caps: List<Cap>, val menu: List<Button>) : Control
  data class Reply(val re: String, val status: String, val text: String, val more: Boolean, val next: Long?, val job: String?) : Control
  data class Confirm(val id: String, val re: String?, val cmdHash: String?, val text: String, val yes: String, val no: String, val ttlSeconds: Int) : Control
  data class Menu(val id: String, val title: String, val buttons: List<Button>) : Control
  data class Form(val id: String, val re: String?, val title: String, val cmd: String, val fields: List<Arg>) : Control
  data class Job(val job: String, val state: String, val progress: Double?, val label: String, val tail: String?, val exit: Int?) : Control {
    val finished: Boolean get() = state in setOf("done", "failed", "stopped")
  }
  /** What this phone sent: a command, a tap on a card, or a submitted form. */
  data class Cmd(val id: String, val cmd: String, val args: JsonObject?) : Control
  data class Tap(val id: String, val ref: String, val value: String) : Control
  data class FormSubmit(val id: String, val ref: String, val values: JsonObject) : Control
  /** The newest [rev] of an id is the card. */
  data class Card(val id: String, val rev: Int, val from: String, val thread: String, val text: String, val blocks: List<Block>, val expiresAt: java.time.Instant?, /** Short words to read aloud in voice mode. */ val say: String? = null) : Control
  /** A button ([what] = its id) or a form ([what] = form id) used on the card [ref] while it was at [rev]. */
  data class Act(val id: String, val ref: String, val rev: Int, val what: String, val label: String, val danger: Boolean, val ts: Long = 0) : Control
}

object ControlCodec {
  /** Stored form of a control message: `{"k":kind,"d":{...}}` (k first, so queries can match the start). */
  fun raw(kind: String, d: JsonObject): String =
    HubJson.encodeToString(JsonObject.serializer(), buildJsonObject { put("k", kind); put("d", d) })

  /** The kind and data of a stored raw control message. */
  fun rawParts(raw: String?): Pair<String, JsonObject>? {
    val obj = runCatching { HubJson.parseToJsonElement(raw ?: return null) as? JsonObject }.getOrNull() ?: return null
    return (obj.str("k") ?: return null) to (obj["d"] as? JsonObject ?: return null)
  }

  fun parseRaw(raw: String?, mine: Boolean = false): Control? {
    val obj = runCatching { HubJson.parseToJsonElement(raw ?: return null) as? JsonObject }.getOrNull() ?: return null
    return parse(obj.str("k") ?: return null, obj["d"] as? JsonObject ?: return null, mine)
  }

  /** [mine]: sent by this phone (a `form` is then a submit, not a form to fill). */
  fun parse(kind: String, d: JsonObject, mine: Boolean): Control? = runCatching { parseUnsafe(kind, d, mine) }.getOrNull()

  fun parse(e: Envelope, mine: Boolean): Control? = parse(e.kind, e.data ?: return null, mine)

  private fun parseUnsafe(kind: String, d: JsonObject, mine: Boolean): Control? = when (kind) {
    ControlKind.HELLO -> Control.Hello(
      d.int("v") ?: 1, d.str("name") ?: "Device", d.str("caps_rev"),
      d.arr("caps").mapNotNull { (it as? JsonObject)?.let(::cap) },
      d.arr("menu").mapNotNull { (it as? JsonObject)?.let(::button) },
    )
    ControlKind.REPLY -> Control.Reply(
      d.str("re").orEmpty(), d.str("status") ?: "ok", d.str("text").orEmpty(), d.bool("more"),
      (d["next"] as? JsonPrimitive)?.longOrNull, d.str("job"),
    )
    ControlKind.CONFIRM -> Control.Confirm(
      d.str("id") ?: return null, d.str("re"), d.str("cmdHash"), d.str("text").orEmpty(),
      d.str("yes") ?: "Yes", d.str("no") ?: "No", d.int("ttl") ?: 60,
    )
    ControlKind.MENU -> Control.Menu(d.str("id").orEmpty(), d.str("title").orEmpty(), d.arr("buttons").mapNotNull { (it as? JsonObject)?.let(::button) })
    ControlKind.FORM ->
      if (mine) Control.FormSubmit(d.str("id").orEmpty(), d.str("ref") ?: return null, d["values"] as? JsonObject ?: JsonObject(emptyMap()))
      else Control.Form(d.str("id") ?: return null, d.str("re"), d.str("title").orEmpty(), d.str("cmd").orEmpty(), d.arr("fields").mapNotNull { (it as? JsonObject)?.let(::arg) })
    ControlKind.JOB -> Control.Job(
      d.str("job") ?: return null, d.str("state") ?: "running", (d["progress"] as? JsonPrimitive)?.doubleOrNull,
      d.str("label").orEmpty(), d.str("tail"), d.int("exit"),
    )
    ControlKind.CMD -> Control.Cmd(d.str("id").orEmpty(), d.str("cmd") ?: return null, d["args"] as? JsonObject)
    ControlKind.TAP -> Control.Tap(d.str("id").orEmpty(), d.str("ref") ?: return null, d.str("value").orEmpty())
    ControlKind.CARD -> CardCodec.card(d)
    ControlKind.ACT -> CardCodec.act(d)
    else -> null
  }

  private fun arg(o: JsonObject): Arg? {
    val name = o.str("name") ?: return null
    return Arg(name, o.str("type") ?: "text", o.bool("required"), o.str("label") ?: name, o.arr("choices").mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
  }
  private fun cap(o: JsonObject): Cap? = Cap(
    o.str("name") ?: return null, o.str("label") ?: o.str("name").orEmpty(), o.arr("args").mapNotNull { (it as? JsonObject)?.let(::arg) },
    o.bool("danger"), o.bool("heavy"), o.bool("needsAuth"), o.str("group"),
  )
  private fun button(o: JsonObject): Button? = Button(o.str("label") ?: o.str("cmd") ?: return null, o.str("cmd") ?: return null, o["args"] as? JsonObject)

  /** One short line for the chat list, search and export. */
  fun summary(c: Control): String = when (c) {
    is Control.Hello -> "${c.name} is ready (${c.caps.size} commands)"
    is Control.Reply -> c.text
    is Control.Confirm -> c.text
    is Control.Menu -> c.title.ifBlank { "Menu" }
    is Control.Form -> c.title.ifBlank { c.cmd }
    is Control.Job -> "${c.label}: ${c.state}"
    is Control.Cmd -> "▶ " + (listOf(c.cmd) + (c.args?.values?.map { (it as? JsonPrimitive)?.content ?: it.toString() }.orEmpty())).joinToString(" ")
    is Control.Tap -> if (c.value == "yes") "✓ Confirmed" else "✗ Cancelled"
    is Control.FormSubmit -> "Form sent"
    is Control.Card -> c.text
    is Control.Act -> "▶ " + c.label.ifBlank { c.what }
  }

  // ---- what the phone sends ----

  fun cmdData(id: String, cmd: String, args: JsonObject?, nowMs: Long): JsonObject = buildJsonObject {
    put("id", id); put("cmd", cmd); put("ts", nowMs); put("v", 1)
    if (args != null && args.isNotEmpty()) put("args", args)
  }

  fun tapData(id: String, ref: String, value: String, cmdHash: String?): JsonObject = buildJsonObject {
    put("id", id); put("ref", ref); put("value", value)
    if (cmdHash != null) put("cmdHash", cmdHash)
  }

  fun formData(id: String, ref: String, values: JsonObject): JsonObject = buildJsonObject { put("id", id); put("ref", ref); put("values", values) }

  /**
   * [d] of a sent message as a new one: the script answers a repeated `id` with its first reply and refuses
   * a `cmd` or `act` whose `ts` is older than five minutes.
   */
  fun again(kind: String, d: JsonObject, nowMs: Long): JsonObject = JsonObject(
    d + ("id" to JsonPrimitive(kind.take(1) + UUID.randomUUID().toString().take(8))) +
      (if (kind == ControlKind.CMD || kind == ControlKind.ACT) mapOf("ts" to JsonPrimitive(nowMs)) else emptyMap()),
  )

  /**
   * Turns typed text into typed args for [cap]: positional words fill the args in order, the last
   * text arg takes the rest of the line, numbers and booleans keep their JSON type.
   */
  fun argsFromLine(cap: Cap, line: String): JsonObject {
    if (cap.args.isEmpty() || line.isBlank()) return JsonObject(emptyMap())
    val words = line.trim().split(Regex("\\s+"))
    val map = LinkedHashMap<String, JsonElement>()
    cap.args.forEachIndexed { i, a ->
      if (i >= words.size) return@forEachIndexed
      val raw = if (i == cap.args.lastIndex && a.type in setOf("text", "path")) words.drop(i).joinToString(" ") else words[i]
      map[a.name] = typed(a, raw)
    }
    return JsonObject(map)
  }

  /** A form field value in the field's JSON type; blank optional values are left out by the caller. */
  fun typed(a: Arg, raw: String): JsonElement = when (a.type) {
    "number" -> raw.toLongOrNull()?.let { JsonPrimitive(it) } ?: raw.toDoubleOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(raw)
    "bool" -> raw.lowercase().let { if (it in setOf("true", "yes", "on", "1")) JsonPrimitive(true) else if (it in setOf("false", "no", "off", "0")) JsonPrimitive(false) else JsonPrimitive(raw) }
    else -> JsonPrimitive(raw)
  }

  /** Whether a pending confirm card is still usable at [nowMs]. [sentAtMs] is when the card arrived. */
  fun confirmExpired(c: Control.Confirm, sentAtMs: Long, nowMs: Long) = nowMs > sentAtMs + c.ttlSeconds * 1000L

  /**
   * Job cards: one card per run of a job, latest data wins, shown where the run's first update was. A script that
   * was restarted may count its jobs from 1 again: an update after the end of a job starts a new run. The "running"
   * answer to the command is left out once the card is there: it would say so for ever.
   * [raws] are (key, raw) of the messages in order; returns key to the raw to show, or null to hide it.
   */
  fun collapseJobs(raws: List<Pair<String, String?>>): Map<String, String?> {
    val out = HashMap<String, String?>()
    val card = HashMap<String, String>() // job id to the key its running card is shown at
    val answers = HashMap<String, MutableList<String>>() // job id to "running" answers seen so far
    for ((key, raw) in raws) when (val c = parseRaw(raw)) {
      is Control.Job -> {
        val at = card[c.job]
        if (at == null) card[c.job] = key else out[key] = null
        out[at ?: key] = raw
        if (c.finished) card -= c.job
        answers.remove(c.job)?.forEach { out[it] = null }
      }
      is Control.Reply -> c.job?.let { if (c.status == "running") answers.getOrPut(it) { ArrayList() } += key }
      else -> Unit
    }
    return out
  }

  private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
  private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
  private fun JsonObject.bool(k: String): Boolean = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false
  private fun JsonObject.arr(k: String): List<JsonElement> = (this[k] as? JsonArray) ?: emptyList()
}
