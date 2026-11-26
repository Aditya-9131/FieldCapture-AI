package com.fieldcapture.app.extraction

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Validates all extracted records and remote AI JSON responses against a strict schema.
 *
 * Enforces:
 *  - Confidence bounds [0.0, 1.0]
 *  - Non-empty provenance
 *  - Null-only unknowns (rejects hallucinated placeholders like "N/A", "UNKNOWN", "TBD", "00/0000")
 *  - Required fields present in remote vision JSON responses
 */
class ExtractionValidator {

    data class ValidationResult(
        val valid: Boolean,
        val errors: List<String> = emptyList()
    )

    private val forbiddenPlaceholders = setOf(
        "UNKNOWN", "UNKNOWN_MANUFACTURER", "UNKNOWN_MODEL", "UNKNOWN_SERIAL", "UNKNOWN_DATE",
        "N/A", "NA", "NONE", "TBD", "NULL", "00/0000", "12345678", "XXXXXXXX"
    )

    /** Validates a single [FieldRecord]. */
    fun <T> validateField(fieldName: String, record: FieldRecord<T>): ValidationResult {
        val errors = mutableListOf<String>()

        if (record.confidence.isNaN() || record.confidence !in 0.0..1.0) {
            errors.add("$fieldName: confidence ${record.confidence} out of [0.0, 1.0]")
        }
        if (record.provenance.isBlank()) {
            errors.add("$fieldName: provenance must not be blank")
        }
        if (record.status == ExtractionStatus.UNRESOLVED && record.value != null) {
            errors.add("$fieldName: UNRESOLVED status must have null value")
        }
        if (record.value is String && record.value.trim().uppercase() in forbiddenPlaceholders) {
            errors.add("$fieldName: placeholder '${record.value}' must be null instead")
        }

        return ValidationResult(valid = errors.isEmpty(), errors = errors)
    }

    /** Validates a complete [NameplateResult] against schema rules. */
    fun validateNameplate(result: FieldExtractor.NameplateResult): ValidationResult {
        val errors = mutableListOf<String>()
        listOf(
            "make" to result.make,
            "model" to result.model,
            "serialNumber" to result.serialNumber,
            "manufactureDate" to result.manufactureDate,
            "equipmentType" to result.equipmentType
        ).forEach { (name, field) ->
            errors.addAll(validateField(name, field).errors)
        }
        return ValidationResult(valid = errors.isEmpty(), errors = errors)
    }

    /** Validates a complete [DamageExtractor.DamageResult] / [FieldExtractor.DamageResult]. */
    fun validateDamage(result: FieldExtractor.DamageResult): ValidationResult {
        val errors = mutableListOf<String>()
        listOf(
            "room" to result.room,
            "surface" to result.surface,
            "damageType" to result.damageType,
            "roughSize" to result.roughSize
        ).forEach { (name, field) ->
            errors.addAll(validateField(name, field).errors)
        }
        if (result.estimatedSqFt < 0.0) errors.add("estimatedSqFt must be >= 0")
        return ValidationResult(valid = errors.isEmpty(), errors = errors)
    }

    /** Validates a complete [FieldExtractor.NoteResult]. */
    fun validateNote(result: FieldExtractor.NoteResult): ValidationResult {
        val errors = mutableListOf<String>()
        listOf(
            "location" to result.location,
            "component" to result.component,
            "observation" to result.observation,
            "condition" to result.condition,
            "repairCategory" to result.repairCategory
        ).forEach { (name, field) ->
            errors.addAll(validateField(name, field).errors)
        }
        return ValidationResult(valid = errors.isEmpty(), errors = errors)
    }

    /**
     * Strictly validates a raw JSON string returned by a remote vision/LLM proxy
     * before any fields are accepted into the pipeline.
     */
    fun validateRemoteVisionJson(rawJson: String, requiredFieldKeys: List<String>): ValidationResult {
        val errors = mutableListOf<String>()
        val root: JsonObject = try {
            val parsed: JsonElement = JsonParser.parseString(rawJson)
            if (!parsed.isJsonObject) {
                return ValidationResult(false, listOf("Root JSON must be an object"))
            }
            parsed.asJsonObject
        } catch (e: Exception) {
            return ValidationResult(false, listOf("Malformed JSON: ${e.message}"))
        }

        for (key in requiredFieldKeys) {
            if (!root.has(key) || !root.get(key).isJsonObject) {
                errors.add("Missing or non-object field '$key'")
                continue
            }
            val fieldObj = root.getAsJsonObject(key)
            if (!fieldObj.has("value")) errors.add("$key: missing 'value'")
            if (!fieldObj.has("confidence") || !fieldObj.get("confidence").isJsonPrimitive) {
                errors.add("$key: missing numeric 'confidence'")
            } else {
                val conf = runCatching { fieldObj.get("confidence").asDouble }.getOrElse { -1.0 }
                if (conf !in 0.0..1.0) errors.add("$key: confidence $conf out of [0.0, 1.0]")
            }
            if (!fieldObj.has("provenance") || fieldObj.get("provenance").asString.isBlank()) {
                errors.add("$key: missing 'provenance'")
            }
            if (!fieldObj.has("status")) {
                errors.add("$key: missing 'status'")
            } else {
                val statusStr = fieldObj.get("status").asString
                val validStatus = runCatching { ExtractionStatus.valueOf(statusStr) }.isSuccess
                if (!validStatus) errors.add("$key: invalid status '$statusStr'")
            }
            if (fieldObj.has("value") && !fieldObj.get("value").isJsonNull) {
                val valStr = fieldObj.get("value").asString.trim().uppercase()
                if (valStr in forbiddenPlaceholders) {
                    errors.add("$key: forbidden placeholder '$valStr' must be null")
                }
            }
        }

        return ValidationResult(valid = errors.isEmpty(), errors = errors)
    }
}
