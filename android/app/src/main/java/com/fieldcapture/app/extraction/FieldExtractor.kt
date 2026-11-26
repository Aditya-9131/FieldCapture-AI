package com.fieldcapture.app.extraction

/**
 * Unified extraction facade delegating to specialized modular extractors:
 *  - [NameplateExtractor]
 *  - [DamageExtractor]
 *  - [NoteExtractor]
 *  - [ConfidenceEvaluator]
 *  - [ExtractionValidator]
 */
class FieldExtractor(
    private val confidenceEvaluator: ConfidenceEvaluator = ConfidenceEvaluator(),
    private val validator: ExtractionValidator = ExtractionValidator(),
    private val nameplateExtractor: NameplateExtractor = NameplateExtractor(confidenceEvaluator, validator),
    private val damageExtractor: DamageExtractor = DamageExtractor(confidenceEvaluator, validator),
    private val noteExtractor: NoteExtractor = NoteExtractor(confidenceEvaluator, validator),
    private val visionModel: VisionModel = MockVisionModel()
) {

    data class NameplateResult(
        val rawOcrText: String,
        val make: FieldRecord<String>,
        val model: FieldRecord<String>,
        val serialNumber: FieldRecord<String>,
        val manufactureDate: FieldRecord<String>,
        val equipmentType: FieldRecord<String>,
        val electricalRating: FieldRecord<String>? = null
    )

    data class DamageResult(
        val room: FieldRecord<String>,
        val surface: FieldRecord<String>,
        val damageType: FieldRecord<String>,
        val roughSize: FieldRecord<String>,
        val estimatedSqFt: Double,
        val widthFt: Double,
        val heightFt: Double
    )

    data class NoteResult(
        val freeText: String,
        val location: FieldRecord<String>,
        val component: FieldRecord<String>,
        val observation: FieldRecord<String>,
        val condition: FieldRecord<String>,
        val repairCategory: FieldRecord<String>,
        val observationType: FieldRecord<String>,
        val affectedMaterial: FieldRecord<String>,
        val severity: FieldRecord<String>,
        val recommendedAction: FieldRecord<String>
    )

    data class MoistureResult(
        val moisturePercent: FieldRecord<Double>,
        val location: FieldRecord<String>,
        val classification: FieldRecord<String>
    )

    fun extractNameplate(rawOcrText: String, imageQualityScore: Double = 1.0): NameplateResult =
        nameplateExtractor.extract(rawOcrText, imageQualityScore)

    fun extractDamage(
        roomParam: String,
        surfaceParam: String,
        visualClues: String = "water_stain dark discoloration",
        visionSizeEstimateSqFt: Double = 32.0,
        imageQualityScore: Double = 1.0
    ): DamageResult =
        damageExtractor.extract(roomParam, surfaceParam, visualClues, visionSizeEstimateSqFt, imageQualityScore)

    fun extractNote(freeText: String): NoteResult =
        noteExtractor.extract(freeText)

    fun extractMoisture(value: Double, unit: String, location: String): MoistureResult {
        val classification = when {
            value >= 30.0 -> "saturated_category_3"
            value >= 16.0 -> "elevated_wet"
            else -> "dry_standard"
        }
        return MoistureResult(
            moisturePercent = FieldRecord(value, 0.95, "voice_command_numeric", ExtractionStatus.EXTRACTED),
            location = FieldRecord(location.ifBlank { null }, if (location.isNotBlank()) 0.90 else 0.0, "voice_command_location", if (location.isNotBlank()) ExtractionStatus.EXTRACTED else ExtractionStatus.UNRESOLVED),
            classification = FieldRecord(classification, 0.95, "iicrc_s500_threshold", ExtractionStatus.EXTRACTED)
        )
    }
}
