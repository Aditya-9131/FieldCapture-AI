package com.fieldcapture.app.extraction

/**
 * Extracts structured domain fields from technician free-text voice notes:
 *  - Location
 *  - Component
 *  - Observation
 *  - Condition
 *  - Potential repair category
 *
 * Unknown fields are represented as null with [ExtractionStatus.UNRESOLVED].
 */
class NoteExtractor(
    private val confidenceEvaluator: ConfidenceEvaluator = ConfidenceEvaluator(),
    private val validator: ExtractionValidator = ExtractionValidator()
) {

    private val knownLocations = listOf(
        "by the cabinet", "under the sink", "near the water heater", "by the door",
        "near the kitchen sink", "inside cupboard", "near bathroom door",
        "kitchen", "bathroom", "basement", "utility room", "hallway", "attic", "laundry room"
    )

    fun extract(freeText: String): FieldExtractor.NoteResult {
        val clean = freeText.trim()
        val lower = clean.lowercase()

        // 1. Location
        val matchedLocation = knownLocations.firstOrNull { lower.contains(it) }
        val locationField: FieldRecord<String> = if (matchedLocation != null) {
            FieldRecord(
                value = matchedLocation,
                confidence = confidenceEvaluator.evaluateConfidence(0.90),
                provenance = "voice_nlp_location_phrase",
                status = ExtractionStatus.EXTRACTED
            )
        } else {
            FieldRecord<String>(null, 0.0, "unresolved", ExtractionStatus.UNRESOLVED)
        }

        // 2. Component
        val componentVal: String? = when {
            lower.contains("subfloor") -> "subfloor"
            lower.contains("floor") -> "floor"
            lower.contains("baseboard") -> "baseboard"
            lower.contains("drywall") || lower.contains("wall") -> "drywall"
            lower.contains("ceiling") -> "ceiling"
            lower.contains("cabinet") || lower.contains("cupboard") -> "cabinet"
            lower.contains("sink") -> "sink"
            lower.contains("door") -> "door"
            lower.contains("supply line") || lower.contains("pipe") -> "plumbing_supply_line"
            lower.contains("water heater") -> "water_heater"
            else -> null
        }
        val componentField: FieldRecord<String> = if (componentVal != null) {
            FieldRecord(componentVal, confidenceEvaluator.evaluateConfidence(0.93), "voice_nlp_component", ExtractionStatus.EXTRACTED)
        } else {
            FieldRecord<String>(null, 0.0, "unresolved", ExtractionStatus.UNRESOLVED)
        }

        // 3. Observation & Condition & Potential Repair Category
        var observationVal: String? = null
        var conditionVal: String? = null
        var repairCategoryVal: String? = null
        var legacyObsType: String = "unresolved"
        var legacyMaterial: String = "unresolved"
        var legacySeverity: String = "unresolved"
        var legacyAction: String = "unresolved"
        var conf: Double = 0.0

        when {
            (lower.contains("subfloor") || lower.contains("floor")) && (lower.contains("soft") || lower.contains("give") || lower.contains("spongy")) -> {
                observationVal = "soft / spongy subfloor"
                conditionVal = "severe_structural"
                repairCategoryVal = "subfloor_replacement"
                legacyObsType = "soft_subfloor"
                legacyMaterial = "3/4 inch plywood/OSB subfloor"
                legacySeverity = "severe_structural"
                legacyAction = "cut_and_replace_subfloor"
                conf = 0.96
            }
            lower.contains("mold") || lower.contains("mildew") || lower.contains("musty") || lower.contains("damp smell") -> {
                observationVal = "suspected microbial / mold growth or damp smell"
                conditionVal = "high_containment_required"
                repairCategoryVal = "mold_remediation"
                legacyObsType = "mold_growth"
                legacyMaterial = "organic_substrate_wallboard"
                legacySeverity = "high_containment_required"
                legacyAction = "hepa_vacuum_and_antimicrobial_barrier"
                conf = 0.94
            }
            lower.contains("baseboard") && (lower.contains("swollen") || lower.contains("pulling")) -> {
                observationVal = "swollen or detaching trim"
                conditionVal = "moderate_water_damage"
                repairCategoryVal = "trim_detach_and_dispose"
                legacyObsType = "swollen_trim"
                legacyMaterial = "MDF baseboard"
                legacySeverity = "moderate"
                legacyAction = "detach_and_dispose"
                conf = 0.92
            }
            lower.contains("water leaking") || lower.contains("leak") -> {
                observationVal = "active water leak"
                conditionVal = "active_source"
                repairCategoryVal = "source_mitigation"
                legacyObsType = "water_leak"
                legacyMaterial = componentVal ?: "plumbing"
                legacySeverity = "severe_active"
                legacyAction = "stop_water_source"
                conf = 0.95
            }
            lower.contains("stain") -> {
                observationVal = "water stain"
                conditionVal = "prior_or_current_water_damage"
                repairCategoryVal = "stain_blocking_and_paint"
                legacyObsType = "water_stain"
                legacyMaterial = componentVal ?: "building_material"
                legacySeverity = "moderate"
                legacyAction = "seal_and_paint"
                conf = 0.88
            }
            clean.isNotBlank() -> {
                observationVal = clean
                conditionVal = "requires_inspection"
                repairCategoryVal = "general_restoration_review"
                legacyObsType = "general_observation"
                legacyMaterial = componentVal ?: "building_material"
                legacySeverity = "moderate"
                legacyAction = "inspect_and_monitor"
                conf = 0.80
            }
        }

        val obsStatus = if (observationVal != null) ExtractionStatus.EXTRACTED else ExtractionStatus.UNRESOLVED
        val condStatus = if (conditionVal != null) ExtractionStatus.EXTRACTED else ExtractionStatus.UNRESOLVED
        val repStatus = if (repairCategoryVal != null) ExtractionStatus.EXTRACTED else ExtractionStatus.UNRESOLVED

        val result = FieldExtractor.NoteResult(
            freeText = freeText,
            location = locationField,
            component = componentField,
            observation = FieldRecord(observationVal, confidenceEvaluator.evaluateConfidence(conf), "voice_nlp_entity_extractor", obsStatus),
            condition = FieldRecord(conditionVal, confidenceEvaluator.evaluateConfidence(conf), "voice_nlp_entity_extractor", condStatus),
            repairCategory = FieldRecord(repairCategoryVal, confidenceEvaluator.evaluateConfidence(conf), "voice_nlp_entity_extractor", repStatus),
            observationType = FieldRecord(legacyObsType, conf, "voice_nlp_entity_extractor", obsStatus),
            affectedMaterial = FieldRecord(legacyMaterial, conf, "voice_nlp_entity_extractor", obsStatus),
            severity = FieldRecord(legacySeverity, conf, "voice_nlp_entity_extractor", condStatus),
            recommendedAction = FieldRecord(legacyAction, conf, "voice_nlp_entity_extractor", repStatus)
        )

        validator.validateNote(result)
        return result
    }
}
