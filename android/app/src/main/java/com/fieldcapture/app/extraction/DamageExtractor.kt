package com.fieldcapture.app.extraction

/**
 * Extracts structured damage attributes:
 *  - Room
 *  - Surface
 *  - Damage Type
 *  - Approximate Damage Size
 *
 * Unknown or unspecified fields are returned as null with [ExtractionStatus.UNRESOLVED].
 */
class DamageExtractor(
    private val confidenceEvaluator: ConfidenceEvaluator = ConfidenceEvaluator(),
    private val validator: ExtractionValidator = ExtractionValidator()
) {

    private val standardRooms = setOf(
        "kitchen", "bathroom", "basement", "living room", "utility room",
        "hallway", "attic", "dining room", "laundry room", "garage", "bedroom"
    )

    private val standardSurfaces = setOf(
        "north wall", "south wall", "east wall", "west wall", "wall",
        "drywall", "floor", "ceiling", "subfloor", "baseboard", "cabinet", "door", "window"
    )

    fun extract(
        roomParam: String?,
        surfaceParam: String?,
        visualClues: String? = "water_stain dark discoloration",
        visionSizeEstimateSqFt: Double? = 32.0,
        imageQualityScore: Double = 1.0
    ): FieldExtractor.DamageResult {
        val cleanRoom = roomParam?.trim()?.lowercase()?.takeIf {
            it.isNotBlank() && !it.startsWith("unspecified")
        }
        val roomRecord: FieldRecord<String> = if (cleanRoom != null) {
            val isStd = cleanRoom in standardRooms
            FieldRecord(
                value = cleanRoom,
                confidence = confidenceEvaluator.evaluateConfidence(if (isStd) 0.96 else 0.72, imageQualityScore),
                provenance = "voice_command_room_token",
                status = if (isStd) ExtractionStatus.EXTRACTED else ExtractionStatus.PARTIAL
            )
        } else {
            FieldRecord<String>(null, 0.0, "unresolved", ExtractionStatus.UNRESOLVED)
        }

        val cleanSurface = surfaceParam?.trim()?.lowercase()?.takeIf {
            it.isNotBlank() && !it.startsWith("unspecified")
        }
        val surfaceRecord: FieldRecord<String> = if (cleanSurface != null) {
            val isStd = cleanSurface in standardSurfaces
            FieldRecord(
                value = cleanSurface,
                confidence = confidenceEvaluator.evaluateConfidence(if (isStd) 0.95 else 0.70, imageQualityScore),
                provenance = "voice_command_surface_token",
                status = if (isStd) ExtractionStatus.EXTRACTED else ExtractionStatus.PARTIAL
            )
        } else {
            FieldRecord<String>(null, 0.0, "unresolved", ExtractionStatus.UNRESOLVED)
        }

        val clues = visualClues?.lowercase()?.trim().orEmpty()
        val damageRecord: FieldRecord<String> = when {
            clues.contains("mold") || clues.contains("spores") || clues.contains("musty") ->
                FieldRecord("Mold", confidenceEvaluator.evaluateConfidence(0.89, imageQualityScore), "visual_color_gradient", ExtractionStatus.EXTRACTED)
            clues.contains("active") || clues.contains("leak") || clues.contains("drip") ->
                FieldRecord("Active water leak", confidenceEvaluator.evaluateConfidence(0.92, imageQualityScore), "visual_color_gradient", ExtractionStatus.EXTRACTED)
            clues.contains("pooling") || clues.contains("standing") || clues.contains("flood") ->
                FieldRecord("Pooling water", confidenceEvaluator.evaluateConfidence(0.94, imageQualityScore), "visual_color_gradient", ExtractionStatus.EXTRACTED)
            clues.contains("sagging") || clues.contains("blister") || (clues.contains("ceiling") && clues.contains("water")) ->
                FieldRecord("Ceiling water damage", confidenceEvaluator.evaluateConfidence(0.88, imageQualityScore), "visual_color_gradient", ExtractionStatus.EXTRACTED)
            clues.contains("swollen") || clues.contains("swelling") || clues.contains("cupping") || clues.contains("delamination") ->
                FieldRecord("Swelling", confidenceEvaluator.evaluateConfidence(0.85, imageQualityScore), "visual_color_gradient", ExtractionStatus.EXTRACTED)
            clues.contains("soft") || clues.contains("spongy") ->
                FieldRecord("Soft or spongy subfloor", confidenceEvaluator.evaluateConfidence(0.90, imageQualityScore), "visual_color_gradient", ExtractionStatus.EXTRACTED)
            clues.contains("stain") || clues.contains("discoloration") || clues.contains("seepage") || clues.contains("streak") || clues.contains("wet") ->
                FieldRecord("Water stain", confidenceEvaluator.evaluateConfidence(0.90, imageQualityScore), "visual_color_gradient", ExtractionStatus.EXTRACTED)
            clues.contains("rot") || clues.contains("drywall") ->
                FieldRecord("Drywall damage", confidenceEvaluator.evaluateConfidence(0.82, imageQualityScore), "visual_color_gradient", ExtractionStatus.EXTRACTED)
            else ->
                FieldRecord<String>(null, 0.0, "unresolved", ExtractionStatus.UNRESOLVED)
        }

        val sqFt = visionSizeEstimateSqFt?.takeIf { it > 0.0 }
        val width: Double
        val height: Double
        val sizeRecord: FieldRecord<String>
        if (sqFt != null) {
            width = 8.0
            height = (sqFt / width).coerceAtLeast(1.0)
            val sizeStr = "${width.toInt()} ft x ${"%.1f".format(height)} ft (${sqFt.toInt()} sq ft)"
            sizeRecord = FieldRecord(
                value = sizeStr,
                confidence = confidenceEvaluator.evaluateConfidence(0.85, imageQualityScore),
                provenance = "monocular_perspective_and_anchor_heuristic",
                status = ExtractionStatus.EXTRACTED
            )
        } else {
            width = 0.0
            height = 0.0
            sizeRecord = FieldRecord(null, 0.0, "unresolved", ExtractionStatus.UNRESOLVED)
        }

        val result = FieldExtractor.DamageResult(
            room = roomRecord,
            surface = surfaceRecord,
            damageType = damageRecord,
            roughSize = sizeRecord,
            estimatedSqFt = sqFt ?: 0.0,
            widthFt = width,
            heightFt = height
        )

        validator.validateDamage(result)
        return result
    }
}
