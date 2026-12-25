package com.example.data.backup

import com.example.data.local.AppDatabase
import com.example.data.model.Assessment
import com.example.data.model.AssessmentIndicator
import com.example.data.model.GroupMember
import com.example.data.model.GroupScore
import com.example.data.model.SchoolClass
import com.example.data.model.Student
import com.example.data.model.StudentGroup
import com.example.data.model.StudentIndicatorScore
import com.example.data.model.StudentScore
import com.example.domain.GradingEngine
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

object BackupJsonCodec {

    fun encode(backup: LishNilaiBackup): String {
        val root = JSONObject().apply {
            put("appId", backup.appId)
            put("format", backup.format)
            put("formatVersion", backup.formatVersion)
            put("dbVersion", backup.dbVersion)
            put("createdAt", backup.createdAt)
            put("createdAtIso", backup.createdAtIso)

            put("classes", JSONArray().apply {
                backup.classes.forEach { c ->
                    put(JSONObject().apply {
                        put("id", c.id)
                        put("name", c.name)
                        put("subject", c.subject)
                        put("academicYear", c.academicYear)
                        put("semester", c.semester)
                        put("defaultKkm", c.defaultKkm)
                        put("createdAt", c.createdAt)
                    })
                }
            })

            put("students", JSONArray().apply {
                backup.students.forEach { s ->
                    put(JSONObject().apply {
                        put("id", s.id)
                        put("classId", s.classId)
                        put("nis", s.nis)
                        put("name", s.name)
                        put("gender", s.gender)
                        put("notes", s.notes)
                    })
                }
            })

            put("groups", JSONArray().apply {
                backup.groups.forEach { g ->
                    put(JSONObject().apply {
                        put("id", g.id)
                        put("classId", g.classId)
                        put("name", g.name)
                        put("description", g.description)
                    })
                }
            })

            put("groupMembers", JSONArray().apply {
                backup.groupMembers.forEach { m ->
                    put(JSONObject().apply {
                        put("id", m.id)
                        put("groupId", m.groupId)
                        put("studentId", m.studentId)
                    })
                }
            })

            put("assessments", JSONArray().apply {
                backup.assessments.forEach { a ->
                    put(JSONObject().apply {
                        put("id", a.id)
                        put("classId", a.classId)
                        put("title", a.title)
                        put("topic", a.topic)
                        put("category", a.category)
                        put("isGroupAssessment", a.isGroupAssessment)
                        put("kkm", a.kkm)
                        put("minScore", a.minScore)
                        put("maxScore", a.maxScore)
                        put("weightType", a.weightType)
                        put("targetMinScore", a.targetMinScore)
                        put("targetMaxScore", a.targetMaxScore)
                        put("aspectCount", a.aspectCount)
                        put("aspect1Name", a.aspect1Name)
                        put("aspect2Name", a.aspect2Name)
                        put("aspect3Name", a.aspect3Name)
                        put("aspect4Name", a.aspect4Name)
                        put("aspect5Name", a.aspect5Name)
                        put("aspect6Name", a.aspect6Name)
                        put("aspect7Name", a.aspect7Name)
                        put("createdAt", a.createdAt)
                        // V2 backup / V4 DB fields
                        put("inputMethod", a.inputMethod)
                        put("calculationMethod", a.calculationMethod)
                        put("resultScale", a.resultScale)
                        put("scoringMode", a.scoringMode)
                        put("individualWeight", a.individualWeight)
                        put("groupWeight", a.groupWeight)
                        put("maxFinalScore", a.maxFinalScore)
                        put("bonusScale", a.bonusScale)
                        put("indicatorsConfigured", a.indicatorsConfigured)
                    })
                }
            })

            put("scores", JSONArray().apply {
                backup.scores.forEach { sc ->
                    put(JSONObject().apply {
                        put("id", sc.id)
                        put("assessmentId", sc.assessmentId)
                        put("studentId", sc.studentId)
                        put("aspect1Score", sc.aspect1Score)
                        put("aspect2Score", sc.aspect2Score)
                        put("aspect3Score", sc.aspect3Score)
                        put("aspect4Score", sc.aspect4Score)
                        put("aspect5Score", sc.aspect5Score)
                        put("aspect6Score", sc.aspect6Score)
                        put("aspect7Score", sc.aspect7Score)
                        put("bonusScore", sc.bonusScore)
                        put("finalScore", sc.finalScore)
                        put("notes", sc.notes)
                        put("updatedAt", sc.updatedAt)
                        // V2 backup / V4 DB fields
                        if (sc.rawBaseScore != null) put("rawBaseScore", sc.rawBaseScore) else put("rawBaseScore", JSONObject.NULL)
                        put("bonusValue", sc.bonusValue)
                        if (sc.individualScore != null) put("individualScore", sc.individualScore) else put("individualScore", JSONObject.NULL)
                        if (sc.groupScore != null) put("groupScore", sc.groupScore) else put("groupScore", JSONObject.NULL)
                        put("resultScaleSnapshot", sc.resultScaleSnapshot)
                        put("configSnapshotJson", sc.configSnapshotJson)
                        put("isLockedHistorical", sc.isLockedHistorical)
                    })
                }
            })

            put("indicators", JSONArray().apply {
                backup.indicators.forEach { ind ->
                    put(JSONObject().apply {
                        put("id", ind.id)
                        put("assessmentId", ind.assessmentId)
                        put("name", ind.name)
                        put("weight", ind.weight)
                        put("sortOrder", ind.sortOrder)
                        put("isActive", ind.isActive)
                    })
                }
            })

            put("indicatorScores", JSONArray().apply {
                backup.indicatorScores.forEach { isc ->
                    put(JSONObject().apply {
                        put("id", isc.id)
                        put("scoreId", isc.scoreId)
                        put("assessmentId", isc.assessmentId)
                        put("studentId", isc.studentId)
                        put("indicatorId", isc.indicatorId)
                        if (isc.scoreValue != null) put("scoreValue", isc.scoreValue) else put("scoreValue", JSONObject.NULL)
                        put("indicatorNameSnapshot", isc.indicatorNameSnapshot)
                        put("indicatorWeightSnapshot", isc.indicatorWeightSnapshot)
                    })
                }
            })

            put("groupScores", JSONArray().apply {
                backup.groupScores.forEach { gs ->
                    put(JSONObject().apply {
                        put("id", gs.id)
                        put("assessmentId", gs.assessmentId)
                        put("groupId", gs.groupId)
                        put("rawBaseScore", gs.rawBaseScore)
                        put("bonusValue", gs.bonusValue)
                        put("finalScore", gs.finalScore)
                        put("notes", gs.notes)
                        put("indicatorScoresJson", gs.indicatorScoresJson)
                        put("updatedAt", gs.updatedAt)
                    })
                }
            })
        }
        return root.toString(2)
    }

    fun decodeAndValidate(rawJson: String): RestoreValidationResult {
        if (rawJson.isBlank()) {
            return RestoreValidationResult.Invalid("File cadangan kosong.")
        }
        if (rawJson.toByteArray(Charsets.UTF_8).size > BackupConstants.MAX_BACKUP_FILE_SIZE_BYTES) {
            return RestoreValidationResult.Invalid("Ukuran file cadangan terlalu besar (maksimal 20 MB).")
        }

        val root = try {
            JSONObject(rawJson)
        } catch (e: JSONException) {
            return RestoreValidationResult.Invalid("Format file bukan JSON yang valid.")
        }

        val appId = root.optString("appId", "")
        if (appId != BackupConstants.APP_ID) {
            return RestoreValidationResult.Invalid("File cadangan bukan berasal dari aplikasi LishNilai.")
        }

        val format = root.optString("format", "")
        if (format != BackupConstants.FORMAT_NAME) {
            return RestoreValidationResult.Invalid("Identitas format cadangan tidak dikenali.")
        }

        if (!root.has("formatVersion") || root.isNull("formatVersion")) {
            return RestoreValidationResult.Invalid("Informasi versi format backup tidak ditemukan.")
        }
        val formatVersion = try {
            root.getInt("formatVersion")
        } catch (e: JSONException) {
            return RestoreValidationResult.Invalid("Versi format backup tidak valid.")
        }
        if (formatVersion < BackupConstants.MIN_SUPPORTED_FORMAT_VERSION || formatVersion > BackupConstants.FORMAT_VERSION) {
            return RestoreValidationResult.Invalid(
                "Versi format backup ($formatVersion) tidak didukung oleh aplikasi ini (maksimal v${BackupConstants.FORMAT_VERSION})."
            )
        }

        if (!root.has("dbVersion") || root.isNull("dbVersion")) {
            return RestoreValidationResult.Invalid("Informasi versi database backup tidak ditemukan.")
        }
        val dbVersion = try {
            root.getInt("dbVersion")
        } catch (e: JSONException) {
            return RestoreValidationResult.Invalid("Versi database backup tidak valid.")
        }
        if (dbVersion < 1 || dbVersion > AppDatabase.DATABASE_VERSION) {
            return RestoreValidationResult.Invalid(
                "Versi database backup (v$dbVersion) lebih baru atau tidak didukung (aplikasi mendukung hingga v${AppDatabase.DATABASE_VERSION})."
            )
        }

        if (!root.has("createdAt") || root.isNull("createdAt")) {
            return RestoreValidationResult.Invalid("Tanggal pembuatan backup tidak ditemukan.")
        }
        val createdAt = try {
            root.getLong("createdAt")
        } catch (e: JSONException) {
            return RestoreValidationResult.Invalid("Tanggal pembuatan backup tidak valid.")
        }
        if (createdAt <= 0L) {
            return RestoreValidationResult.Invalid("Tanggal pembuatan backup tidak valid.")
        }
        val createdAtIso = root.optString("createdAtIso", BackupConstants.formatIsoTimestamp(createdAt))

        val requiredSections = listOf("classes", "students", "groups", "groupMembers", "assessments", "scores")
        for (section in requiredSections) {
            if (!root.has(section) || root.isNull(section) || root.optJSONArray(section) == null) {
                return RestoreValidationResult.Invalid("Data '$section' tidak lengkap atau rusak di dalam file cadangan.")
            }
        }

        return try {
            val classes = parseClasses(root.getJSONArray("classes"))
            val students = parseStudents(root.getJSONArray("students"))
            val groups = parseGroups(root.getJSONArray("groups"))
            val rawGroupMembers = parseGroupMembers(root.getJSONArray("groupMembers"))
            val assessments = parseAssessments(root.getJSONArray("assessments"))
            val scores = parseScores(root.getJSONArray("scores"))

            // Optional V2 arrays (default empty when restoring Phase 1 v1 backup)
            val indicators = root.optJSONArray("indicators")?.let { parseIndicators(it) } ?: emptyList()
            val indicatorScores = root.optJSONArray("indicatorScores")?.let { parseIndicatorScores(it) } ?: emptyList()
            val groupScores = root.optJSONArray("groupScores")?.let { parseGroupScores(it) } ?: emptyList()

            val cleanGroupMembers = rawGroupMembers.distinctBy { Pair(it.groupId, it.studentId) }

            val backup = LishNilaiBackup(
                appId = appId,
                format = format,
                formatVersion = formatVersion,
                dbVersion = dbVersion,
                createdAt = createdAt,
                createdAtIso = createdAtIso,
                classes = classes,
                students = students,
                groups = groups,
                groupMembers = cleanGroupMembers,
                assessments = assessments,
                scores = scores,
                indicators = indicators,
                indicatorScores = indicatorScores,
                groupScores = groupScores
            )

            val integrityError = validateIntegrity(backup)
            if (integrityError != null) {
                RestoreValidationResult.Invalid(integrityError)
            } else {
                RestoreValidationResult.Valid(backup, backup.toSummary())
            }
        } catch (e: IllegalArgumentException) {
            RestoreValidationResult.Invalid(e.message ?: "Struktur data di dalam file cadangan tidak valid.")
        } catch (e: JSONException) {
            RestoreValidationResult.Invalid("Isi data di dalam file cadangan rusak atau tidak sesuai format.")
        }
    }

    fun validateIntegrity(backup: LishNilaiBackup): String? {
        if (backup.classes.map { it.id }.toSet().size != backup.classes.size) {
            return "Terdapat ID kelas duplikat dalam file cadangan."
        }
        if (backup.students.map { it.id }.toSet().size != backup.students.size) {
            return "Terdapat ID siswa duplikat dalam file cadangan."
        }
        if (backup.groups.map { it.id }.toSet().size != backup.groups.size) {
            return "Terdapat ID kelompok duplikat dalam file cadangan."
        }
        if (backup.groupMembers.map { it.id }.toSet().size != backup.groupMembers.size) {
            return "Terdapat ID anggota kelompok duplikat dalam file cadangan."
        }
        if (backup.assessments.map { it.id }.toSet().size != backup.assessments.size) {
            return "Terdapat ID penilaian duplikat dalam file cadangan."
        }
        if (backup.scores.map { it.id }.toSet().size != backup.scores.size) {
            return "Terdapat ID skor duplikat dalam file cadangan."
        }
        if (backup.indicators.map { it.id }.toSet().size != backup.indicators.size) {
            return "Terdapat ID indikator duplikat dalam file cadangan."
        }
        if (backup.indicatorScores.map { it.id }.toSet().size != backup.indicatorScores.size) {
            return "Terdapat ID skor indikator duplikat dalam file cadangan."
        }
        if (backup.groupScores.map { it.id }.toSet().size != backup.groupScores.size) {
            return "Terdapat ID skor kelompok duplikat dalam file cadangan."
        }

        val classIds = backup.classes.map { it.id }.toSet()
        val studentMap = backup.students.associateBy { it.id }
        val groupMap = backup.groups.associateBy { it.id }
        val assessmentIds = backup.assessments.map { it.id }.toSet()
        val scoreIds = backup.scores.map { it.id }.toSet()
        val indicatorIds = backup.indicators.map { it.id }.toSet()

        if (backup.students.any { it.classId !in classIds }) {
            return "Terdapat data siswa yang merujuk ke kelas yang tidak ada."
        }
        if (backup.groups.any { it.classId !in classIds }) {
            return "Terdapat data kelompok yang merujuk ke kelas yang tidak ada."
        }
        if (backup.assessments.any { it.classId !in classIds }) {
            return "Terdapat data penilaian yang merujuk ke kelas yang tidak ada."
        }
        if (backup.indicators.any { it.assessmentId !in assessmentIds }) {
            return "Terdapat indikator yang merujuk ke penilaian yang tidak ada."
        }

        for (member in backup.groupMembers) {
            val group = groupMap[member.groupId]
                ?: return "Terdapat anggota kelompok yang merujuk ke kelompok yang tidak ada."
            val student = studentMap[member.studentId]
                ?: return "Terdapat anggota kelompok yang merujuk ke siswa yang tidak ada."
            if (group.classId != student.classId) {
                return "Terdapat anggota kelompok dari kelas yang berbeda dengan kelompoknya."
            }
        }

        val scorePairSet = mutableSetOf<Pair<Long, Long>>()
        for (score in backup.scores) {
            if (score.assessmentId !in assessmentIds) {
                return "Terdapat skor yang merujuk ke penilaian yang tidak ada."
            }
            if (score.studentId !in studentMap) {
                return "Terdapat skor yang merujuk ke siswa yang tidak ada."
            }
            val pair = Pair(score.assessmentId, score.studentId)
            if (!scorePairSet.add(pair)) {
                return "Terdapat duplikasi nilai untuk siswa dan penilaian yang sama."
            }
        }

        val indScorePairSet = mutableSetOf<Pair<Long, Long>>()
        for (isc in backup.indicatorScores) {
            if (isc.scoreId !in scoreIds || isc.assessmentId !in assessmentIds ||
                isc.studentId !in studentMap || isc.indicatorId !in indicatorIds
            ) {
                return "Terdapat relasi skor indikator yang tidak valid dalam file cadangan."
            }
            if (!indScorePairSet.add(Pair(isc.studentId, isc.indicatorId))) {
                return "Terdapat duplikasi skor indikator untuk siswa yang sama."
            }
        }

        val groupScorePairSet = mutableSetOf<Pair<Long, Long>>()
        for (gs in backup.groupScores) {
            if (gs.assessmentId !in assessmentIds || gs.groupId !in groupMap) {
                return "Terdapat skor kelompok yang merujuk ke penilaian/kelompok yang tidak ada."
            }
            if (!groupScorePairSet.add(Pair(gs.assessmentId, gs.groupId))) {
                return "Terdapat duplikasi skor kelompok untuk penilaian yang sama."
            }
        }

        return null
    }

    private fun parseClasses(array: JSONArray): List<SchoolClass> = List(array.length()) { i ->
        val o = array.getJSONObject(i)
        SchoolClass(
            id = o.requirePositiveLong("id", "classes"),
            name = o.requireNonBlankString("name", "classes"),
            subject = o.optString("subject", "Umum"),
            academicYear = o.optString("academicYear", "2025/2026"),
            semester = o.optString("semester", "Ganjil"),
            defaultKkm = o.optInt("defaultKkm", 75),
            createdAt = o.optLong("createdAt", System.currentTimeMillis())
        )
    }

    private fun parseStudents(array: JSONArray): List<Student> = List(array.length()) { i ->
        val o = array.getJSONObject(i)
        Student(
            id = o.requirePositiveLong("id", "students"),
            classId = o.requirePositiveLong("classId", "students"),
            nis = o.optString("nis", ""),
            name = o.requireNonBlankString("name", "students"),
            gender = o.optString("gender", "L"),
            notes = o.optString("notes", "")
        )
    }

    private fun parseGroups(array: JSONArray): List<StudentGroup> = List(array.length()) { i ->
        val o = array.getJSONObject(i)
        StudentGroup(
            id = o.requirePositiveLong("id", "groups"),
            classId = o.requirePositiveLong("classId", "groups"),
            name = o.requireNonBlankString("name", "groups"),
            description = o.optString("description", "")
        )
    }

    private fun parseGroupMembers(array: JSONArray): List<GroupMember> = List(array.length()) { i ->
        val o = array.getJSONObject(i)
        GroupMember(
            id = o.requirePositiveLong("id", "groupMembers"),
            groupId = o.requirePositiveLong("groupId", "groupMembers"),
            studentId = o.requirePositiveLong("studentId", "groupMembers")
        )
    }

    private fun parseAssessments(array: JSONArray): List<Assessment> = List(array.length()) { i ->
        val o = array.getJSONObject(i)
        val isGroup = o.optBoolean("isGroupAssessment", false)
        val defaultMode = if (isGroup) GradingEngine.MODE_GROUP_ONLY else GradingEngine.MODE_INDIVIDUAL_ONLY
        Assessment(
            id = o.requirePositiveLong("id", "assessments"),
            classId = o.requirePositiveLong("classId", "assessments"),
            title = o.requireNonBlankString("title", "assessments"),
            topic = o.optString("topic", ""),
            category = o.optString("category", "Tugas"),
            isGroupAssessment = isGroup,
            kkm = o.optInt("kkm", 75),
            minScore = o.optInt("minScore", 1),
            maxScore = o.optInt("maxScore", 5),
            weightType = o.optString("weightType", "1-5"),
            targetMinScore = o.optFiniteDouble("targetMinScore", 67.0),
            targetMaxScore = o.optFiniteDouble("targetMaxScore", 90.0),
            aspectCount = o.optInt("aspectCount", 3).coerceIn(1, 7),
            aspect1Name = o.optString("aspect1Name", "Pemahaman Konsep"),
            aspect2Name = o.optString("aspect2Name", "Keterampilan / Kerapian"),
            aspect3Name = o.optString("aspect3Name", "Ketepatan Waktu"),
            aspect4Name = o.optString("aspect4Name", "Kerjasama Tim"),
            aspect5Name = o.optString("aspect5Name", "Presentasi & Komunikasi"),
            aspect6Name = o.optString("aspect6Name", "Kreativitas / Inovasi"),
            aspect7Name = o.optString("aspect7Name", "Kemandirian"),
            createdAt = o.optLong("createdAt", System.currentTimeMillis()),
            // V4 defaults ensure v1 backups behave identically to legacy format
            inputMethod = o.optString("inputMethod", GradingEngine.INPUT_LEGACY_RANGE),
            calculationMethod = o.optString("calculationMethod", GradingEngine.CALC_AVERAGE),
            resultScale = o.optString("resultScale", GradingEngine.SCALE_0_100),
            scoringMode = o.optString("scoringMode", defaultMode),
            individualWeight = o.optFiniteDouble("individualWeight", 50.0),
            groupWeight = o.optFiniteDouble("groupWeight", 50.0),
            maxFinalScore = o.optFiniteDouble("maxFinalScore", 100.0),
            bonusScale = o.optString("bonusScale", GradingEngine.SCALE_0_100),
            indicatorsConfigured = o.optBoolean("indicatorsConfigured", false)
        )
    }

    private fun parseScores(array: JSONArray): List<StudentScore> = List(array.length()) { i ->
        val o = array.getJSONObject(i)
        val bonusInt = o.optInt("bonusScore", 0)
        val finalSc = o.optFiniteDouble("finalScore", 0.0)
        StudentScore(
            id = o.requirePositiveLong("id", "scores"),
            assessmentId = o.requirePositiveLong("assessmentId", "scores"),
            studentId = o.requirePositiveLong("studentId", "scores"),
            aspect1Score = o.optInt("aspect1Score", 0),
            aspect2Score = o.optInt("aspect2Score", 0),
            aspect3Score = o.optInt("aspect3Score", 0),
            aspect4Score = o.optInt("aspect4Score", 0),
            aspect5Score = o.optInt("aspect5Score", 0),
            aspect6Score = o.optInt("aspect6Score", 0),
            aspect7Score = o.optInt("aspect7Score", 0),
            bonusScore = bonusInt,
            finalScore = finalSc,
            notes = o.optString("notes", ""),
            updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
            rawBaseScore = o.optNullableFiniteDouble("rawBaseScore") ?: (finalSc - bonusInt),
            bonusValue = o.optFiniteDouble("bonusValue", bonusInt.toDouble()),
            individualScore = o.optNullableFiniteDouble("individualScore"),
            groupScore = o.optNullableFiniteDouble("groupScore"),
            resultScaleSnapshot = o.optString("resultScaleSnapshot", GradingEngine.SCALE_0_100),
            configSnapshotJson = o.optString("configSnapshotJson", ""),
            isLockedHistorical = o.optBoolean("isLockedHistorical", true)
        )
    }

    private fun parseIndicators(array: JSONArray): List<AssessmentIndicator> = List(array.length()) { i ->
        val o = array.getJSONObject(i)
        AssessmentIndicator(
            id = o.requirePositiveLong("id", "indicators"),
            assessmentId = o.requirePositiveLong("assessmentId", "indicators"),
            name = o.requireNonBlankString("name", "indicators"),
            weight = o.optFiniteDouble("weight", 1.0).coerceAtLeast(0.0),
            sortOrder = o.optInt("sortOrder", i),
            isActive = o.optBoolean("isActive", true)
        )
    }

    private fun parseIndicatorScores(array: JSONArray): List<StudentIndicatorScore> = List(array.length()) { i ->
        val o = array.getJSONObject(i)
        StudentIndicatorScore(
            id = o.requirePositiveLong("id", "indicatorScores"),
            scoreId = o.requirePositiveLong("scoreId", "indicatorScores"),
            assessmentId = o.requirePositiveLong("assessmentId", "indicatorScores"),
            studentId = o.requirePositiveLong("studentId", "indicatorScores"),
            indicatorId = o.requirePositiveLong("indicatorId", "indicatorScores"),
            scoreValue = o.optNullableFiniteDouble("scoreValue"),
            indicatorNameSnapshot = o.optString("indicatorNameSnapshot", ""),
            indicatorWeightSnapshot = o.optFiniteDouble("indicatorWeightSnapshot", 1.0)
        )
    }

    private fun parseGroupScores(array: JSONArray): List<GroupScore> = List(array.length()) { i ->
        val o = array.getJSONObject(i)
        GroupScore(
            id = o.requirePositiveLong("id", "groupScores"),
            assessmentId = o.requirePositiveLong("assessmentId", "groupScores"),
            groupId = o.requirePositiveLong("groupId", "groupScores"),
            rawBaseScore = o.optFiniteDouble("rawBaseScore", 0.0),
            bonusValue = o.optFiniteDouble("bonusValue", 0.0),
            finalScore = o.optFiniteDouble("finalScore", 0.0),
            notes = o.optString("notes", ""),
            indicatorScoresJson = o.optString("indicatorScoresJson", "{}"),
            updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
        )
    }

    private fun JSONObject.requirePositiveLong(key: String, section: String): Long {
        if (!has(key) || isNull(key)) {
            throw IllegalArgumentException("Kolom '$key' wajib ada pada '$section'.")
        }
        val value = getLong(key)
        if (value <= 0L) {
            throw IllegalArgumentException("Nilai '$key' pada '$section' tidak valid.")
        }
        return value
    }

    private fun JSONObject.requireNonBlankString(key: String, section: String): String {
        if (!has(key) || isNull(key)) {
            throw IllegalArgumentException("Kolom '$key' wajib ada pada '$section'.")
        }
        val value = getString(key)
        if (value.isBlank()) {
            throw IllegalArgumentException("Nilai '$key' pada '$section' tidak boleh kosong.")
        }
        return value
    }

    private fun JSONObject.optFiniteDouble(key: String, defaultValue: Double): Double {
        if (!has(key) || isNull(key)) return defaultValue
        val value = getDouble(key)
        if (!value.isFinite()) {
            throw IllegalArgumentException("Nilai angka '$key' tidak valid.")
        }
        return value
    }

    private fun JSONObject.optNullableFiniteDouble(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val value = getDouble(key)
        if (!value.isFinite()) {
            throw IllegalArgumentException("Nilai angka '$key' tidak valid.")
        }
        return value
    }
}
