package com.fieldcapture.app.extraction

import android.util.Log

/**
 * LineItemEngine maps structured field extractions and tech walk-through notes
 * into standard restoration estimate line items.
 */
class LineItemEngine {

    data class LineItem(
        val lineItemId: String,
        val code: String,
        val description: String,
        val quantity: Double,
        val unit: String,
        val unitPriceUsd: Double,
        val totalPriceUsd: Double,
        val derivedFromCaptures: List<String>,
        val rationale: String
    )

    fun generateEstimateLineItems(
        nameplates: List<Pair<String, FieldExtractor.NameplateResult>>,
        damages: List<Pair<String, FieldExtractor.DamageResult>>,
        notes: List<Pair<String, FieldExtractor.NoteResult>>
    ): List<LineItem> {
        val items = mutableListOf<LineItem>()
        var counter = 1

        // 1. Process Water Heater / Appliance Captures
        for ((capId, np) in nameplates) {
            val eqType = np.equipmentType.value
            if (eqType == "water_heater" || eqType == "dishwasher") {
                // Detach & Reset
                items.add(
                    LineItem(
                        lineItemId = "LINE-${String.format("%03d", counter++)}",
                        code = "APP-DET-DISC",
                        description = "Safely disconnect, drain, detach and stage appliance (${np.make.value} ${np.equipmentType})",
                        quantity = 1.0,
                        unit = "unit",
                        unitPriceUsd = 185.00,
                        totalPriceUsd = 185.00,
                        derivedFromCaptures = listOf(capId),
                        rationale = "Required for water extraction and flood cut access behind appliance"
                    )
                )

                // Mechanical Inspection
                items.add(
                    LineItem(
                        lineItemId = "LINE-${String.format("%03d", counter++)}",
                        code = "APP-INSP-REC",
                        description = "Mechanical appliance diagnostic inspection (${np.model.value}, S/N: ${np.serialNumber.value})",
                        quantity = 1.0,
                        unit = "unit",
                        unitPriceUsd = 95.00,
                        totalPriceUsd = 95.00,
                        derivedFromCaptures = listOf(capId),
                        rationale = "Verify age and tank integrity against catastrophic rupture warranty"
                    )
                )
            }
        }

        // 2. Process Damaged Surfaces (Walls, Floors, Ceilings)
        var totalWallLinearFt = 0.0
        var totalFloorSqFt = 0.0
        var totalCeilingSqFt = 0.0
        val wallCaptureIds = mutableListOf<String>()
        val floorCaptureIds = mutableListOf<String>()
        val ceilingCaptureIds = mutableListOf<String>()

        for ((capId, dmg) in damages) {
            val s = dmg.surface.value?.lowercase() ?: ""
            if (s.contains("wall")) {
                totalWallLinearFt += dmg.widthFt
                wallCaptureIds.add(capId)
            } else if (s.contains("floor") || s.contains("subfloor")) {
                totalFloorSqFt += dmg.estimatedSqFt
                floorCaptureIds.add(capId)
            } else if (s.contains("ceiling")) {
                totalCeilingSqFt += dmg.estimatedSqFt
                ceilingCaptureIds.add(capId)
            }
        }

        // Drywall Tear Out
        if (totalWallLinearFt > 0) {
            val qty = totalWallLinearFt
            items.add(
                LineItem(
                    lineItemId = "LINE-${String.format("%03d", counter++)}",
                    code = "DRY-TEAR-01",
                    description = "Tear out wet drywall and insulation up to 4ft flood cut, bag for disposal",
                    quantity = qty,
                    unit = "linear ft",
                    unitPriceUsd = 14.75,
                    totalPriceUsd = qty * 14.75,
                    derivedFromCaptures = wallCaptureIds,
                    rationale = "Mitigate wick-up moisture beyond water line along perimeter framing"
                )
            )

            // Baseboard Removal
            items.add(
                LineItem(
                    lineItemId = "LINE-${String.format("%03d", counter++)}",
                    code = "BASE-REM-01",
                    description = "Detach and haul away water-swollen MDF/wood baseboard trim",
                    quantity = qty,
                    unit = "linear ft",
                    unitPriceUsd = 1.95,
                    totalPriceUsd = qty * 1.95,
                    derivedFromCaptures = wallCaptureIds,
                    rationale = "Expose wall cavity for cavity air-injection drying"
                )
            )

            // Drywall Replacement
            val replaceSqFt = qty * 4.0 // 4ft flood cut
            items.add(
                LineItem(
                    lineItemId = "LINE-${String.format("%03d", counter++)}",
                    code = "DRY-INST-01",
                    description = "Hang, tape, float and finish 1/2\" drywall ready for paint",
                    quantity = replaceSqFt,
                    unit = "sq ft",
                    unitPriceUsd = 3.85,
                    totalPriceUsd = replaceSqFt * 3.85,
                    derivedFromCaptures = wallCaptureIds,
                    rationale = "Restore drywall envelope post-drying"
                )
            )

            // Stain-Blocking Primer
            items.add(
                LineItem(
                    lineItemId = "LINE-${String.format("%03d", counter++)}",
                    code = "PT-SEAL-PRM",
                    description = "Apply shellac-based water-stain blocking primer sealant to wall/framing",
                    quantity = replaceSqFt,
                    unit = "sq ft",
                    unitPriceUsd = 1.15,
                    totalPriceUsd = replaceSqFt * 1.15,
                    derivedFromCaptures = wallCaptureIds,
                    rationale = "Seal water tannin bleed-through before color coats"
                )
            )
        }

        // Ceiling Tear Down
        if (totalCeilingSqFt > 0) {
            items.add(
                LineItem(
                    lineItemId = "LINE-${String.format("%03d", counter++)}",
                    code = "CEIL-TEAR-01",
                    description = "Tear down sagging / water-damaged drywall ceiling and wet insulation",
                    quantity = totalCeilingSqFt,
                    unit = "sq ft",
                    unitPriceUsd = 5.40,
                    totalPriceUsd = totalCeilingSqFt * 5.40,
                    derivedFromCaptures = ceilingCaptureIds,
                    rationale = "Prevent ceiling collapse from overhead supply pipe leak"
                )
            )
        }

        // Water Extraction
        val extractionSqFt = (totalFloorSqFt).coerceAtLeast(if (damages.isNotEmpty()) 120.0 else 0.0)
        if (extractionSqFt > 0) {
            items.add(
                LineItem(
                    lineItemId = "LINE-${String.format("%03d", counter++)}",
                    code = "WTR-EXT-01",
                    description = "Water extraction from hard surfaces / subfloor (Cat 1 clean water)",
                    quantity = extractionSqFt,
                    unit = "sq ft",
                    unitPriceUsd = 0.58,
                    totalPriceUsd = extractionSqFt * 0.58,
                    derivedFromCaptures = floorCaptureIds.ifEmpty { damages.map { it.first } },
                    rationale = "Remove standing water from affected rooms"
                )
            )

            // Anti-Microbial Treatment
            items.add(
                LineItem(
                    lineItemId = "LINE-${String.format("%03d", counter++)}",
                    code = "FLR-SUB-DRY",
                    description = "Apply EPA-registered anti-microbial biocide spray to exposed framing & subfloor",
                    quantity = extractionSqFt,
                    unit = "sq ft",
                    unitPriceUsd = 0.42,
                    totalPriceUsd = extractionSqFt * 0.42,
                    derivedFromCaptures = floorCaptureIds.ifEmpty { damages.map { it.first } },
                    rationale = "Prevent microbial spores in warm damp envelope"
                )
            )
        }

        // 3. Process Technician Notes (e.g. Soft Subfloor / Mold)
        for ((capId, note) in notes) {
            if (note.observationType.value == "soft_subfloor") {
                val subfloorSqFt = 48.0 // 4x12 section
                items.add(
                    LineItem(
                        lineItemId = "LINE-${String.format("%03d", counter++)}",
                        code = "FLR-SUB-REP",
                        description = "Cut out and replace degraded 3/4\" OSB/plywood subfloor",
                        quantity = subfloorSqFt,
                        unit = "sq ft",
                        unitPriceUsd = 11.20,
                        totalPriceUsd = subfloorSqFt * 11.20,
                        derivedFromCaptures = listOf(capId),
                        rationale = "Tech note confirmed soft subfloor near cabinet with structural delamination"
                    )
                )
            } else if (note.observationType.value == "mold_growth") {
                items.add(
                    LineItem(
                        lineItemId = "LINE-${String.format("%03d", counter++)}",
                        code = "MOLD-REM-ENC",
                        description = "Polyethylene dust containment barrier & negative air HEPA filtration setup",
                        quantity = 1.0,
                        unit = "room",
                        unitPriceUsd = 320.00,
                        totalPriceUsd = 320.00,
                        derivedFromCaptures = listOf(capId),
                        rationale = "Contain active mold spores during demolition per IICRC S520"
                    )
                )
            } else if (note.observationType.value == "water_leak") {
                items.add(
                    LineItem(
                        lineItemId = "LINE-${String.format("%03d", counter++)}",
                        code = "PLM-STOP-LEAK",
                        description = "Emergency plumbing leak stop / shut off water source",
                        quantity = 1.0,
                        unit = "unit",
                        unitPriceUsd = 125.00,
                        totalPriceUsd = 125.00,
                        derivedFromCaptures = listOf(capId),
                        rationale = "Tech note indicated active water leak"
                    )
                )
            }
        }

        // 4. Equipment Rental Allowances (Dehumidifiers & Air Movers)
        if (damages.isNotEmpty() || notes.isNotEmpty()) {
            items.add(
                LineItem(
                    lineItemId = "LINE-${String.format("%03d", counter++)}",
                    code = "DEHU-XL-DAY",
                    description = "Commercial Low-Grain Refrigerant (LGR) Dehumidifier (3-day drying run)",
                    quantity = 3.0,
                    unit = "unit-day",
                    unitPriceUsd = 145.00,
                    totalPriceUsd = 3.0 * 145.00,
                    derivedFromCaptures = damages.map { it.first },
                    rationale = "Reduce relative humidity to target dry standard (<45% RH)"
                )
            )

            items.add(
                LineItem(
                    lineItemId = "LINE-${String.format("%03d", counter++)}",
                    code = "AIR-MOVR-DAY",
                    description = "Axial / Centrifugal High-Velocity Air Mover (3 fans x 3 days = 9 unit-days)",
                    quantity = 9.0,
                    unit = "unit-day",
                    unitPriceUsd = 42.00,
                    totalPriceUsd = 9.0 * 42.00,
                    derivedFromCaptures = damages.map { it.first },
                    rationale = "Establish laminar airflow across evaporative surfaces"
                )
            )
        }

        Log.i(TAG, "Generated ${items.size} draft line items. Total estimate: $${items.sumOf { it.totalPriceUsd }}")
        return items
    }

    companion object {
        const val TAG = "LineItemEngine"
    }
}
