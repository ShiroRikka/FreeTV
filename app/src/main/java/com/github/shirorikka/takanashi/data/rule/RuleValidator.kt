package com.github.shirorikka.takanashi.data.rule

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI
import java.util.regex.Pattern

/**
 * 规则文件严格校验（纯函数）：整文件原子校验，任一字段非法即拒收整条并返回字段级错误。
 *
 * 规则文件仅允许 `id / name / api / version / author`（拒绝未知字段），
 * 不接受 JSON 数组、规则 URL 或旧 `{cache_time, api_site}` 配置。
 */
object RuleValidator {

    val ALLOWED_FIELDS: Set<String> = setOf("id", "name", "api", "version", "author")

    const val MAX_ID_LENGTH = 40
    const val MAX_NAME_CODE_POINTS = 30
    const val MAX_AUTHOR_CODE_POINTS = 40

    private val ID_PATTERN = Regex("^[a-z0-9][a-z0-9-]*$")

    /** Extended_Pictographic 字符属性（Java 21 用 IsExtended_Pictographic；旧环境回退手写区间）。 */
    private val EMOJI_PATTERN: Pattern? = try {
        Pattern.compile("\\p{IsExtended_Pictographic}")
    } catch (_: Exception) {
        null
    }

    /** 解析并校验规则 JSON 原文。 */
    fun validate(rawJson: String): RuleValidationResult {
        val element = try {
            Json.parseToJsonElement(rawJson)
        } catch (_: Exception) {
            return RuleValidationResult.Invalid(
                listOf(RuleFieldError("root", "不是合法的 JSON")),
            )
        }
        return when (element) {
            is JsonArray -> RuleValidationResult.Invalid(
                listOf(RuleFieldError("root", "仅支持单条规则对象，不接受 JSON 数组")),
            )
            is JsonObject -> validateRuleObject(element)
            else -> RuleValidationResult.Invalid(
                listOf(RuleFieldError("root", "规则必须是单条规则 JSON 对象")),
            )
        }
    }

    /** 校验已解析的规则对象。 */
    fun validateRuleObject(obj: JsonObject): RuleValidationResult {
        val errors = mutableListOf<RuleFieldError>()

        val unknown = obj.keys.filterNot { it in ALLOWED_FIELDS }
        unknown.sorted().forEach { key ->
            val hint = if (key == "cache_time" || key == "api_site") "（不支持旧播放源配置格式）" else ""
            errors += RuleFieldError(key, "不支持的字段：$key$hint")
        }

        val id = stringField(obj, "id", errors)
        if (id != null) validateId(id)?.let { errors += RuleFieldError("id", it) }

        val name = stringField(obj, "name", errors)
        if (name != null) validateName(name)?.let { errors += RuleFieldError("name", it) }

        val api = stringField(obj, "api", errors)
        if (api != null) validateApi(api)?.let { errors += RuleFieldError("api", it) }

        var version = 1
        val versionElement = obj["version"]
        if (versionElement != null && versionElement !is JsonNull) {
            val primitive = versionElement as? JsonPrimitive
            val parsed = if (primitive != null && !primitive.isString) {
                primitive.content.trim().toIntOrNull()
            } else {
                null
            }
            if (parsed == null || parsed < 1) {
                errors += RuleFieldError("version", "version 必须是不小于 1 的整数")
            } else {
                version = parsed
            }
        }

        var author: String? = null
        val authorElement = obj["author"]
        if (authorElement != null && authorElement !is JsonNull) {
            val primitive = authorElement as? JsonPrimitive
            if (primitive == null || !primitive.isString) {
                errors += RuleFieldError("author", "author 必须是字符串")
            } else {
                val raw = primitive.content
                validateAuthor(raw)?.let { errors += RuleFieldError("author", it) } ?: run {
                    author = raw
                }
            }
        }

        if (errors.isNotEmpty()) return RuleValidationResult.Invalid(errors)
        return RuleValidationResult.Valid(
            InstalledRule(
                id = id!!,
                name = name!!,
                api = api!!,
                version = version,
                author = author,
            ),
        )
    }

    private fun stringField(
        obj: JsonObject,
        key: String,
        errors: MutableList<RuleFieldError>,
    ): String? {
        val element = obj[key]
        if (element == null) {
            errors += RuleFieldError(key, "缺少字段：$key")
            return null
        }
        if (element !is JsonPrimitive || !element.isString) {
            errors += RuleFieldError(key, "$key 必须是字符串")
            return null
        }
        return element.content
    }

    fun validateId(id: String): String? {
        if (id.isEmpty()) return "规则标识不能为空"
        if (id.length > MAX_ID_LENGTH) return "规则标识不能超过 $MAX_ID_LENGTH 个字符"
        if (!ID_PATTERN.matches(id)) return "规则标识只能使用小写字母、数字与连字符，且以字母或数字开头"
        return null
    }

    fun validateName(name: String): String? {
        val codePoints = name.codePointCount(0, name.length)
        if (codePoints !in 1..MAX_NAME_CODE_POINTS) return "名称长度须为 1–$MAX_NAME_CODE_POINTS 个字符"
        if (name.any { Character.isISOControl(it.code) }) return "名称不能包含控制字符"
        if (name.first().isWhitespace() || name.last().isWhitespace()) return "名称不能以空白开头或结尾"
        var previousWasWhitespace = false
        var index = 0
        while (index < name.length) {
            val cp = name.codePointAt(index)
            val isWhitespace = Character.isWhitespace(cp) || Character.isSpaceChar(cp)
            if (isWhitespace && previousWasWhitespace) return "名称不能包含连续空白"
            previousWasWhitespace = isWhitespace
            index += Character.charCount(cp)
        }
        if (hasPictographic(name)) return "名称不能包含 emoji 或图形符号"
        val first = name.first()
        val last = name.last()
        if (first == '-' || first == '·' || last == '-' || last == '·') return "名称首尾不能是 - 或 ·"
        return null
    }

    private fun hasPictographic(name: String): Boolean {
        val pattern = EMOJI_PATTERN
        if (pattern != null) return pattern.matcher(name).find()
        var i = 0
        while (i < name.length) {
            val cp = name.codePointAt(i)
            if (
                cp in 0x1F000..0x1FAFF ||
                cp in 0x2600..0x27BF ||
                cp == 0x00A9 || cp == 0x00AE || cp == 0x203C || cp == 0x2122 ||
                cp == 0x2139 || cp in 0x2194..0x21AA || cp in 0x2300..0x23FF ||
                cp in 0x2B00..0x2BFF
            ) {
                return true
            }
            i += Character.charCount(cp)
        }
        return false
    }

    fun validateApi(api: String): String? {
        if (api.isEmpty()) return "api 不能为空"
        if (api.any { it.isWhitespace() || it.isISOControl() }) return "api 不能包含空白或控制字符"
        if (!api.startsWith("http://", ignoreCase = true) && !api.startsWith("https://", ignoreCase = true)) {
            return "api 必须以 http:// 或 https:// 开头"
        }
        val uri = try {
            URI(api)
        } catch (_: Exception) {
            return "api 不是合法 URL"
        }
        val scheme = uri.scheme
        if (scheme == null || (!scheme.equals("http", true) && !scheme.equals("https", true))) {
            return "api 必须以 http:// 或 https:// 开头"
        }
        if (uri.rawUserInfo != null || uri.rawAuthority?.contains('@') == true) {
            return "api 不能包含用户名或密码"
        }
        if (uri.host.isNullOrBlank()) return "api 必须包含非空主机名"
        return null
    }

    fun validateAuthor(author: String): String? {
        val codePoints = author.codePointCount(0, author.length)
        if (codePoints !in 1..MAX_AUTHOR_CODE_POINTS) return "author 长度须为 1–$MAX_AUTHOR_CODE_POINTS 个字符"
        if (author.any { Character.isISOControl(it.code) }) return "author 不能包含控制字符"
        if (author.isBlank()) return "author 不能为空白"
        return null
    }

    /** 校验下架墓碑对象（供测试与仓库工具复用）。 */
    fun validateDeprecated(obj: JsonObject): List<RuleFieldError> {
        val errors = mutableListOf<RuleFieldError>()
        val id = stringField(obj, "id", errors)
        if (id != null) validateId(id)?.let { errors += RuleFieldError("id", it) }
        val name = stringField(obj, "name", errors)
        if (name != null) validateName(name)?.let { errors += RuleFieldError("name", it) }
        val api = stringField(obj, "api", errors)
        if (api != null) validateApi(api)?.let { errors += RuleFieldError("api", it) }
        val versionElement = obj["version"]
        val version = (versionElement as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toIntOrNull()
        if (version == null || version < 1) errors += RuleFieldError("version", "version 必须是不小于 1 的整数")
        val deprecatedAt = stringField(obj, "deprecatedAt", errors)
        if (deprecatedAt != null && !DATE_PATTERN.matches(deprecatedAt)) {
            errors += RuleFieldError("deprecatedAt", "deprecatedAt 必须是 UTC YYYY-MM-DD")
        }
        val reasonElement = obj["reason"]
        if (reasonElement != null && reasonElement !is JsonNull) {
            val reason = (reasonElement as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (reason == null) {
                errors += RuleFieldError("reason", "reason 必须是字符串")
            } else if (reason.codePointCount(0, reason.length) > MAX_REASON_CODE_POINTS) {
                errors += RuleFieldError("reason", "reason 不能超过 $MAX_REASON_CODE_POINTS 个字符")
            }
        }
        val allowed = setOf("id", "name", "api", "version", "deprecatedAt", "reason")
        obj.keys.filterNot { it in allowed }.forEach { errors += RuleFieldError(it, "不支持的字段：$it") }
        return errors
    }

    private val DATE_PATTERN = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private const val MAX_REASON_CODE_POINTS = 80
}
