package com.example.domain

import com.example.data.model.Assessment
import com.example.data.model.AssessmentIndicator
import com.example.data.model.Student
import com.example.data.model.StudentScore
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Core pure-Kotlin grading & aggregation engine for LishNilai V2.
 *
 * Guarantees:
 * - Unscored / null values are never treated as 0.
 * - Weighted average uses: sum(score * weight) / sum(scored weights).
 * - Explicit, consistent conversion between 1-5 scale and 0-100 scale (e.g. 4.0/5 -> 80.0/100).
 * - Bonus is kept separate from raw base score, supports negative/positive values,
 *   and aligns units with the active result scale.
 */
object GradingEngine {

    const val INPUT_SCALE_1_5 = "SCALE_1_5"
    const val INPUT_MANUAL_NUMERIC = "MANUAL_NUMERIC"
    const val INPUT_LEGACY_RANGE = "LEGACY_RANGE"

    const val CALC_AVERAGE = "AVERAGE"
    const val CALC_WEIGHTED_AVERAGE = "WEIGHTED_AVERAGE"

    const val SCALE_0_100 = "SCALE_0_100"
    const val SCALE_1_5 = "SCALE_1_5"

    const val MODE_INDIVIDUAL_ONLY = "INDIVIDUAL_ONLY"
    const val MODE_GROUP_ONLY = "GROUP_ONLY"
    const val MODE_COMBINED = "COMBINED"

    const val SCALE_1_5_TO_100_FACTOR = 20.0

    val SCALE_1_5_LABELS: Map<Int, String> = linkedMapOf(
        1 to "Sangat Kurang",
        2 to "Kurang",
        3 to "Cukup",
        4 to "Bagus",
        5 to "Bagus Sekali"
    )

    data class IndicatorInput(
        val indicatorId: Long,
        val name: String,
        val weight: Double,
        val scoreValue: Double? // null = belum dinilai
    )

    data class ScoreCalculationResult(
        val rawBaseScore: Double?,      // Before bonus, in resultScale (null if no indicator scored)
        val effectiveBonus: Double,     // Converted into resultScale
        val finalScore: Double?,        // Clamped to [0.0, maxFinalScore], null if no indicator scored
        val scoredIndicatorCount: Int,
        val totalActiveWeightUsed: Double,
        val resultScale: String
    )

    data class StudentAggregation(
        val student: Student,
        val assessmentScores: Map<Long, Double?>, // null = belum dinilai
        val averageScore: Double?,                // null if no scored assessments
        val scoredCount: Int,
        val unscoredCount: Int,
        val belowKkmCount: Int,
        val isBelowKkm: Boolean
    )

    data class ClassAggregation(
        val studentAggregations: List<StudentAggregation>,
        val classAverage: Double?,
        val highestScore: Double?,
        val lowestScore: Double?,
        val scoredStudentCount: Int,
        val unscoredStudentCount: Int,
        val passedStudentCount: Int,
        val passRatePercent: Int?,
        val totalBelowKkmCases: Int
    )

    data class ValidationResult(
        val isValid: Boolean,
        val errorMessage: String? = null
    )

    // === VALIDATION ===

    fun validateIndicatorWeights(indicators: List<AssessmentIndicator>): ValidationResult {
        if (indicators.isEmpty()) {
            return ValidationResult(false, "Minimal harus ada 1 indikator penilaian.")
        }
        indicators.forEach { ind ->
            if (ind.name.isBlank()) {
                return ValidationResult(false, "Nama indikator tidak boleh kosong.")
            }
            if (!ind.weight.isFinite() || ind.weight < 0.0) {
                return ValidationResult(false, "Bobot indikator '${ind.name}' tidak boleh negatif.")
            }
        }
        val totalWeight = indicators.filter { it.isActive }.sumOf { it.weight }
        if (totalWeight <= 0.0) {
            return ValidationResult(false, "Total bobot indikator aktif harus lebih dari 0.")
        }
        return ValidationResult(true)
    }

    fun validateAssessmentConfig(
        minScore: Int,
        maxScore: Int,
        targetMinScore: Double,
        targetMaxScore: Double,
        kkm: Int,
        resultScale: String,
        maxFinalScore: Double,
        scoringMode: String,
        individualWeight: Double,
        groupWeight: Double
    ): ValidationResult {
        if (minScore >= maxScore) {
            return ValidationResult(false, "Nilai minimum skala harus lebih kecil dari maksimum.")
        }
        if (!targetMinScore.isFinite() || !targetMaxScore.isFinite() || targetMinScore > targetMaxScore) {
            return ValidationResult(false, "Rentang target nilai minimum tidak boleh melebihi maksimum.")
        }
        if (!maxFinalScore.isFinite() || maxFinalScore <= 0.0) {
            return ValidationResult(false, "Batas maksimum nilai akhir harus lebih dari 0.")
        }
        val maxAllowed = if (resultScale == SCALE_1_5) 5.0 else 100.0
        if (kkm < 0 || kkm.toDouble() > maxAllowed && maxFinalScore <= maxAllowed) {
            return ValidationResult(false, "Nilai KKM harus berada pada rentang 0 hingga ${formatScore(maxAllowed)}.")
        }
        if (scoringMode == MODE_COMBINED) {
            if (!individualWeight.isFinite() || individualWeight < 0.0 ||
                !groupWeight.isFinite() || groupWeight < 0.0
            ) {
                return ValidationResult(false, "Bobot individu dan kelompok tidak boleh negatif.")
            }
            if (individualWeight + groupWeight <= 0.0) {
                return ValidationResult(false, "Total bobot individu dan kelompok harus lebih dari 0.")
            }
        }
        return ValidationResult(true)
    }

    // === CONVERSION HELPERS ===

    /**
     * Converts a score value explicitly between SCALE_1_5 and SCALE_0_100.
     * Example: 4.0 on SCALE_1_5 -> 80.0 on SCALE_0_100.
     */
    fun convertScore(value: Double, fromScale: String, toScale: String): Double {
        if (fromScale == toScale) return round1(value)
        val converted = when {
            fromScale == SCALE_1_5 && toScale == SCALE_0_100 -> value * SCALE_1_5_TO_100_FACTOR
            fromScale == SCALE_0_100 && toScale == SCALE_1_5 -> value / SCALE_1_5_TO_100_FACTOR
            else -> value
        }
        return round1(converted)
    }

    /**
     * Converts a bonus value explicitly into the target resultScale.
     */
    fun convertBonus(bonus: Double, bonusScale: String, resultScale: String): Double {
        if (!bonus.isFinite()) return 0.0
        if (bonusScale == resultScale) return bonus
        return when {
            bonusScale == SCALE_1_5 && resultScale == SCALE_0_100 -> bonus * SCALE_1_5_TO_100_FACTOR
            bonusScale == SCALE_0_100 && resultScale == SCALE_1_5 -> bonus / SCALE_1_5_TO_100_FACTOR
            else -> bonus
        }
    }

    /**
     * Converts a KKM threshold explicitly to the desired display scale.
     */
    fun convertKkm(kkm: Int, assessmentScale: String, displayScale: String): Double {
        return convertScore(kkm.toDouble(), assessmentScale, displayScale)
    }

    fun getMaxScaleValue(resultScale: String, maxFinalScore: Double? = null): Double {
        if (maxFinalScore != null && maxFinalScore.isFinite() && maxFinalScore > 0.0) {
            return maxFinalScore
        }
        return if (resultScale == SCALE_1_5) 5.0 else 100.0
    }

    fun round1(value: Double): Double = (value * 10.0).roundToInt() / 10.0

    fun formatScore(value: Double?, scale: String = SCALE_0_100): String {
        if (value == null || !value.isFinite()) return "-"
        return if (scale == SCALE_1_5) {
            String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
        } else {
            String.format(Locale.US, "%.1f", value)
        }
    }

    // === CORE CALCULATION ===

    /**
     * Calculates an indicator-based score using either AVERAGE or WEIGHTED_AVERAGE.
     * Unscored (null) indicators are EXCLUDED from numerator and denominator.
     */
    fun calculateFromIndicators(
        inputs: List<IndicatorInput>,
        inputMethod: String,
        calculationMethod: String,
        resultScale: String,
        sourceMinScore: Int = 1,
        sourceMaxScore: Int = 5,
        legacyTargetMin: Double = 67.0,
        legacyTargetMax: Double = 90.0,
        bonusValue: Double = 0.0,
        bonusScale: String = resultScale,
        maxFinalScore: Double = if (resultScale == SCALE_1_5) 5.0 else 100.0
    ): ScoreCalculationResult {
        val scored = inputs.filter { it.scoreValue != null && it.scoreValue!!.isFinite() }
        if (scored.isEmpty()) {
            return ScoreCalculationResult(
                rawBaseScore = null,
                effectiveBonus = 0.0,
                finalScore = null,
                scoredIndicatorCount = 0,
                totalActiveWeightUsed = 0.0,
                resultScale = resultScale
            )
        }

        val aggregatedRaw: Double
        val usedWeight: Double

        if (calculationMethod == CALC_WEIGHTED_AVERAGE) {
            val validWeighted = scored.filter { it.weight >= 0.0 && it.weight.isFinite() }
            val sumWeight = validWeighted.sumOf { it.weight }
            if (sumWeight <= 0.0) {
                aggregatedRaw = scored.map { it.scoreValue!! }.average()
                usedWeight = scored.size.toDouble()
            } else {
                aggregatedRaw = validWeighted.sumOf { it.scoreValue!! * it.weight } / sumWeight
                usedWeight = sumWeight
            }
        } else {
            aggregatedRaw = scored.map { it.scoreValue!! }.average()
            usedWeight = scored.size.toDouble()
        }

        val baseScore = when (inputMethod) {
            INPUT_LEGACY_RANGE -> {
                val base100 = if (sourceMaxScore == sourceMinScore) {
                    legacyTargetMax
                } else {
                    val ratio = ((aggregatedRaw - sourceMinScore) / (sourceMaxScore - sourceMinScore).toDouble())
                        .coerceIn(0.0, 1.0)
                    legacyTargetMin + ratio * (legacyTargetMax - legacyTargetMin)
                }
                convertScore(base100, SCALE_0_100, resultScale)
            }
            INPUT_SCALE_1_5 -> {
                if (resultScale == SCALE_1_5) aggregatedRaw else aggregatedRaw * SCALE_1_5_TO_100_FACTOR
            }
            else -> {
                // MANUAL_NUMERIC: normalize against sourceMaxScore if target is different scale
                when {
                    resultScale == SCALE_0_100 && sourceMaxScore == 5 -> aggregatedRaw * SCALE_1_5_TO_100_FACTOR
                    resultScale == SCALE_1_5 && sourceMaxScore == 100 -> aggregatedRaw / SCALE_1_5_TO_100_FACTOR
                    else -> aggregatedRaw
                }
            }
        }

        val effectiveBonus = convertBonus(bonusValue, bonusScale, resultScale)
        val cap = maxFinalScore.takeIf { it.isFinite() && it > 0.0 }
            ?: if (resultScale == SCALE_1_5) 5.0 else 100.0
        val finalClamped = (baseScore + effectiveBonus).coerceIn(0.0, cap)

        return ScoreCalculationResult(
            rawBaseScore = round1(baseScore),
            effectiveBonus = round1(effectiveBonus),
            finalScore = round1(finalClamped),
            scoredIndicatorCount = scored.size,
            totalActiveWeightUsed = usedWeight,
            resultScale = resultScale
        )
    }

    /**
     * Combines individual and group scores according to the teacher-configured scoringMode and weights.
     * Never treats a missing side as 0.
     */
    fun combineIndividualAndGroupScore(
        scoringMode: String,
        individualScore: Double?,
        groupScore: Double?,
        individualWeight: Double,
        groupWeight: Double,
        maxFinalScore: Double = 100.0
    ): Double? {
        val raw = when (scoringMode) {
            MODE_INDIVIDUAL_ONLY -> individualScore
            MODE_GROUP_ONLY -> groupScore
            MODE_COMBINED -> {
                when {
                    individualScore != null && groupScore != null -> {
                        val wInd = individualWeight.coerceAtLeast(0.0)
                        val wGrp = groupWeight.coerceAtLeast(0.0)
                        val totalW = wInd + wGrp
                        if (totalW <= 0.0) {
                            (individualScore + groupScore) / 2.0
                        } else {
                            (individualScore * wInd + groupScore * wGrp) / totalW
                        }
                    }
                    individualScore != null -> individualScore
                    groupScore != null -> groupScore
                    else -> null
                }
            }
            else -> individualScore ?: groupScore
        } ?: return null

        val cap = maxFinalScore.takeIf { it.isFinite() && it > 0.0 } ?: 100.0
        return round1(raw.coerceIn(0.0, cap))
    }

    /**
     * Computes consistent aggregation across a list of assessments (either full class or a single selected assessment).
     * Unscored entries are kept null and excluded from averages, min/max, pass rate, and remedial counts.
     */
    fun aggregateClass(
        students: List<Student>,
        assessments: List<Assessment>,
        scoresMap: Map<Pair<Long, Long>, StudentScore>,
        displayScale: String = SCALE_0_100,
        classDefaultKkm: Int = 75
    ): ClassAggregation {
        val defaultKkmConverted = convertKkm(classDefaultKkm, SCALE_0_100, displayScale)

        val studentAggs = students.map { student ->
            val perAssessment = linkedMapOf<Long, Double?>()
            val scoredValues = mutableListOf<Double>()
            var belowKkmCount = 0

            assessments.forEach { assessment ->
                val score = scoresMap[Pair(assessment.id, student.id)]
                if (score == null) {
                    perAssessment[assessment.id] = null
                } else {
                    val savedScale = score.resultScaleSnapshot.ifBlank { assessment.resultScale.ifBlank { SCALE_0_100 } }
                    val convertedScore = convertScore(score.finalScore, savedScale, displayScale)
                    perAssessment[assessment.id] = convertedScore
                    scoredValues.add(convertedScore)

                    val assessmentKkm = convertKkm(assessment.kkm, assessment.resultScale.ifBlank { SCALE_0_100 }, displayScale)
                    if (convertedScore < assessmentKkm) {
                        belowKkmCount++
                    }
                }
            }

            val avg = if (scoredValues.isNotEmpty()) round1(scoredValues.average()) else null
            val isBelow = (avg != null && avg < defaultKkmConverted) || belowKkmCount > 0

            StudentAggregation(
                student = student,
                assessmentScores = perAssessment,
                averageScore = avg,
                scoredCount = scoredValues.size,
                unscoredCount = assessments.size - scoredValues.size,
                belowKkmCount = belowKkmCount,
                isBelowKkm = isBelow
            )
        }

        val scoredAverages = studentAggs.mapNotNull { it.averageScore }
        val classAvg = if (scoredAverages.isNotEmpty()) round1(scoredAverages.average()) else null
        val highest = scoredAverages.maxOrNull()
        val lowest = scoredAverages.minOrNull()
        val scoredStudents = scoredAverages.size
        val passedCount = studentAggs.count { it.averageScore != null && !it.isBelowKkm }
        val passRate = if (scoredStudents > 0) ((passedCount.toDouble() / scoredStudents) * 100.0).roundToInt() else null

        return ClassAggregation(
            studentAggregations = studentAggs,
            classAverage = classAvg,
            highestScore = highest,
            lowestScore = lowest,
            scoredStudentCount = scoredStudents,
            unscoredStudentCount = students.size - scoredStudents,
            passedStudentCount = passedCount,
            passRatePercent = passRate,
            totalBelowKkmCases = studentAggs.sumOf { it.belowKkmCount }
        )
    }

    /**
     * Legacy compatibility helper used by existing 1-7 aspect flows when indicators are not customized.
     */
    fun calculateLegacyNormalizedScore(
        aspectScores: List<Int>,
        aspectCount: Int,
        minScore: Int,
        maxScore: Int,
        targetMinScore: Double = 67.0,
        targetMaxScore: Double = 90.0,
        bonusScore: Int = 0
    ): Double {
        val effectiveCount = aspectCount.coerceIn(1, 7)
        val activeScores = aspectScores.take(effectiveCount)
        val rawSum = activeScores.sum()

        val minPossible = effectiveCount * minScore
        val maxPossible = effectiveCount * maxScore

        val baseScore = if (maxPossible == minPossible) {
            targetMaxScore
        } else {
            val ratio = ((rawSum - minPossible).toDouble() / (maxPossible - minPossible).toDouble()).coerceIn(0.0, 1.0)
            targetMinScore + ratio * (targetMaxScore - targetMinScore)
        }

        return round1((baseScore + bonusScore).coerceIn(0.0, 100.0))
    }

    fun getLegacyAspectNames(assessment: Assessment): List<String> {
        val all = listOf(
            assessment.aspect1Name,
            assessment.aspect2Name,
            assessment.aspect3Name,
            assessment.aspect4Name,
            assessment.aspect5Name,
            assessment.aspect6Name,
            assessment.aspect7Name
        )
        return all.take(assessment.aspectCount.coerceIn(1, 7))
    }
}
