package com.example.data.local

import androidx.room.*
import com.example.data.model.*
import kotlinx.coroutines.flow.Flow

data class ClassStudentCount(
    val classId: Long,
    val studentCount: Int
)

@Dao
interface AppDao {

    // === CLASSES ===
    @Query("SELECT * FROM classes ORDER BY createdAt DESC")
    fun getAllClasses(): Flow<List<SchoolClass>>

    @Query("SELECT * FROM classes ORDER BY id ASC")
    suspend fun getAllClassesDirect(): List<SchoolClass>

    @Query("SELECT * FROM classes WHERE id = :classId LIMIT 1")
    fun getClassById(classId: Long): Flow<SchoolClass?>

    @Query("SELECT * FROM classes WHERE id = :classId LIMIT 1")
    suspend fun getClassDirect(classId: Long): SchoolClass?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClass(schoolClass: SchoolClass): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClasses(classes: List<SchoolClass>): List<Long>

    @Update
    suspend fun updateClass(schoolClass: SchoolClass)

    @Delete
    suspend fun deleteClass(schoolClass: SchoolClass)

    @Query("DELETE FROM classes")
    suspend fun deleteAllClasses()

    // === STUDENTS ===
    @Query("SELECT * FROM students ORDER BY id ASC")
    suspend fun getAllStudentsDirect(): List<Student>

    @Query("SELECT * FROM students WHERE classId = :classId ORDER BY name ASC")
    fun getStudentsByClass(classId: Long): Flow<List<Student>>

    @Query("SELECT * FROM students WHERE classId = :classId ORDER BY name ASC")
    suspend fun getStudentsByClassDirect(classId: Long): List<Student>

    @Query("SELECT * FROM students WHERE id = :studentId LIMIT 1")
    suspend fun getStudentById(studentId: Long): Student?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStudent(student: Student): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStudents(students: List<Student>): List<Long>

    @Update
    suspend fun updateStudent(student: Student)

    @Delete
    suspend fun deleteStudent(student: Student)

    @Query("SELECT * FROM students WHERE id IN (:ids)")
    suspend fun getStudentsByIdsDirect(ids: List<Long>): List<Student>

    @Query("SELECT COUNT(*) FROM students WHERE classId = :classId")
    suspend fun getStudentCountByClassDirect(classId: Long): Int

    @Query("SELECT classId, COUNT(*) as studentCount FROM students GROUP BY classId")
    fun getStudentCountsByClass(): Flow<List<ClassStudentCount>>

    @Query("DELETE FROM students WHERE classId = :classId")
    suspend fun deleteStudentsByClass(classId: Long)

    @Query("DELETE FROM students")
    suspend fun deleteAllStudents()

    // === GROUPS ===
    @Query("SELECT * FROM student_groups ORDER BY id ASC")
    suspend fun getAllGroupsDirect(): List<StudentGroup>

    @Query("SELECT * FROM student_groups WHERE id = :groupId LIMIT 1")
    suspend fun getGroupDirect(groupId: Long): StudentGroup?

    @Query("SELECT * FROM student_groups WHERE classId = :classId ORDER BY name ASC")
    fun getGroupsByClass(classId: Long): Flow<List<StudentGroup>>

    @Query("SELECT * FROM student_groups WHERE classId = :classId ORDER BY name ASC")
    suspend fun getGroupsByClassDirect(classId: Long): List<StudentGroup>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroup(group: StudentGroup): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertGroups(groups: List<StudentGroup>): List<Long>

    @Update
    suspend fun updateGroup(group: StudentGroup)

    @Delete
    suspend fun deleteGroup(group: StudentGroup)

    @Query("DELETE FROM student_groups")
    suspend fun deleteAllGroups()

    // Group Members
    @Query("SELECT * FROM group_members ORDER BY id ASC")
    suspend fun getAllGroupMembersDirect(): List<GroupMember>

    @Query("SELECT * FROM group_members WHERE groupId = :groupId")
    fun getGroupMembers(groupId: Long): Flow<List<GroupMember>>

    @Query("SELECT * FROM group_members WHERE groupId = :groupId")
    suspend fun getGroupMembersDirect(groupId: Long): List<GroupMember>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGroupMember(member: GroupMember): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGroupMembers(members: List<GroupMember>): List<Long>

    @Query("DELETE FROM group_members WHERE groupId = :groupId")
    suspend fun clearGroupMembers(groupId: Long)

    @Query("DELETE FROM group_members WHERE groupId = :groupId AND studentId = :studentId")
    suspend fun removeGroupMember(groupId: Long, studentId: Long)

    @Query("DELETE FROM group_members")
    suspend fun deleteAllGroupMembers()

    @Query("SELECT * FROM group_members WHERE groupId IN (SELECT id FROM student_groups WHERE classId = :classId)")
    fun getAllGroupMembersByClass(classId: Long): Flow<List<GroupMember>>

    @Query("SELECT * FROM group_members WHERE groupId IN (SELECT id FROM student_groups WHERE classId = :classId)")
    suspend fun getAllGroupMembersByClassDirect(classId: Long): List<GroupMember>

    @Query("SELECT * FROM group_members WHERE studentId = :studentId")
    suspend fun getGroupMembersByStudentDirect(studentId: Long): List<GroupMember>

    @Query("SELECT COUNT(*) FROM student_groups WHERE classId = :classId")
    suspend fun getGroupCountByClassDirect(classId: Long): Int

    @Query("DELETE FROM group_members WHERE studentId = :studentId AND groupId IN (SELECT id FROM student_groups WHERE classId = :classId)")
    suspend fun removeStudentFromAllGroupsInClass(studentId: Long, classId: Long)

    @Query("SELECT COUNT(*) FROM group_members WHERE groupId = :groupId AND studentId = :studentId")
    suspend fun countGroupMembership(groupId: Long, studentId: Long): Int

    // === ASSESSMENTS ===
    @Query("SELECT * FROM assessments ORDER BY id ASC")
    suspend fun getAllAssessmentsDirect(): List<Assessment>

    @Query("SELECT * FROM assessments WHERE classId = :classId ORDER BY createdAt DESC")
    fun getAssessmentsByClass(classId: Long): Flow<List<Assessment>>

    @Query("SELECT * FROM assessments WHERE classId = :classId ORDER BY createdAt DESC")
    suspend fun getAssessmentsByClassDirect(classId: Long): List<Assessment>

    @Query("SELECT * FROM assessments WHERE id = :assessmentId LIMIT 1")
    fun getAssessmentById(assessmentId: Long): Flow<Assessment?>

    @Query("SELECT * FROM assessments WHERE id = :assessmentId LIMIT 1")
    suspend fun getAssessmentDirect(assessmentId: Long): Assessment?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAssessment(assessment: Assessment): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAssessments(assessments: List<Assessment>): List<Long>

    @Update
    suspend fun updateAssessment(assessment: Assessment)

    @Delete
    suspend fun deleteAssessment(assessment: Assessment)

    @Query("DELETE FROM assessments")
    suspend fun deleteAllAssessments()

    // === SCORES ===
    @Query("SELECT * FROM student_scores ORDER BY id ASC")
    suspend fun getAllScoresDirect(): List<StudentScore>

    @Query("SELECT * FROM student_scores WHERE assessmentId IN (SELECT id FROM assessments WHERE classId = :classId)")
    fun getAllScoresByClass(classId: Long): Flow<List<StudentScore>>

    @Query("SELECT * FROM student_scores WHERE assessmentId IN (SELECT id FROM assessments WHERE classId = :classId)")
    suspend fun getAllScoresByClassDirect(classId: Long): List<StudentScore>

    @Query("SELECT * FROM student_scores WHERE assessmentId = :assessmentId")
    fun getScoresByAssessment(assessmentId: Long): Flow<List<StudentScore>>

    @Query("SELECT * FROM student_scores WHERE assessmentId = :assessmentId")
    suspend fun getScoresByAssessmentDirect(assessmentId: Long): List<StudentScore>

    @Query("SELECT * FROM student_scores WHERE studentId = :studentId")
    fun getScoresByStudent(studentId: Long): Flow<List<StudentScore>>

    @Query("SELECT * FROM student_scores WHERE studentId = :studentId")
    suspend fun getScoresByStudentDirect(studentId: Long): List<StudentScore>

    @Query("SELECT COUNT(*) FROM student_scores WHERE studentId = :studentId")
    suspend fun getScoreCountByStudentDirect(studentId: Long): Int

    @Query("SELECT COUNT(*) FROM student_scores WHERE assessmentId IN (SELECT id FROM assessments WHERE classId = :classId)")
    suspend fun getScoreCountByClassDirect(classId: Long): Int

    @Query("SELECT COUNT(*) FROM assessments WHERE classId = :classId")
    suspend fun getAssessmentCountByClassDirect(classId: Long): Int

    @Query("SELECT * FROM student_scores WHERE assessmentId = :assessmentId AND studentId = :studentId LIMIT 1")
    suspend fun getScoreByAssessmentAndStudent(assessmentId: Long, studentId: Long): StudentScore?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateScore(score: StudentScore): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateScores(scores: List<StudentScore>)

    @Delete
    suspend fun deleteScore(score: StudentScore)

    @Query("DELETE FROM student_scores WHERE assessmentId = :assessmentId")
    suspend fun deleteScoresByAssessment(assessmentId: Long)

    @Query("DELETE FROM student_scores")
    suspend fun deleteAllScores()

    // === ASSESSMENT INDICATORS (UNLIMITED) ===
    @Query("SELECT * FROM assessment_indicators ORDER BY assessmentId ASC, sortOrder ASC, id ASC")
    suspend fun getAllIndicatorsDirect(): List<AssessmentIndicator>

    @Query("SELECT * FROM assessment_indicators WHERE assessmentId = :assessmentId ORDER BY sortOrder ASC, id ASC")
    fun getIndicatorsByAssessment(assessmentId: Long): Flow<List<AssessmentIndicator>>

    @Query("SELECT * FROM assessment_indicators WHERE assessmentId = :assessmentId ORDER BY sortOrder ASC, id ASC")
    suspend fun getIndicatorsByAssessmentDirect(assessmentId: Long): List<AssessmentIndicator>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIndicator(indicator: AssessmentIndicator): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertIndicators(indicators: List<AssessmentIndicator>): List<Long>

    @Update
    suspend fun updateIndicator(indicator: AssessmentIndicator)

    @Delete
    suspend fun deleteIndicator(indicator: AssessmentIndicator)

    @Query("DELETE FROM assessment_indicators WHERE assessmentId = :assessmentId")
    suspend fun deleteIndicatorsByAssessment(assessmentId: Long)

    @Query("DELETE FROM assessment_indicators")
    suspend fun deleteAllIndicators()

    // === STUDENT INDICATOR SCORES ===
    @Query("SELECT * FROM student_indicator_scores ORDER BY id ASC")
    suspend fun getAllIndicatorScoresDirect(): List<StudentIndicatorScore>

    @Query("SELECT * FROM student_indicator_scores WHERE assessmentId = :assessmentId")
    fun getIndicatorScoresByAssessment(assessmentId: Long): Flow<List<StudentIndicatorScore>>

    @Query("SELECT * FROM student_indicator_scores WHERE assessmentId = :assessmentId")
    suspend fun getIndicatorScoresByAssessmentDirect(assessmentId: Long): List<StudentIndicatorScore>

    @Query("SELECT * FROM student_indicator_scores WHERE scoreId = :scoreId")
    suspend fun getIndicatorScoresByScoreDirect(scoreId: Long): List<StudentIndicatorScore>

    @Query("SELECT * FROM student_indicator_scores WHERE assessmentId = :assessmentId AND studentId = :studentId")
    suspend fun getIndicatorScoresByStudentDirect(assessmentId: Long, studentId: Long): List<StudentIndicatorScore>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateIndicatorScores(scores: List<StudentIndicatorScore>)

    @Query("DELETE FROM student_indicator_scores WHERE scoreId = :scoreId")
    suspend fun deleteIndicatorScoresByScore(scoreId: Long)

    @Query("SELECT * FROM student_indicator_scores WHERE studentId = :studentId")
    suspend fun getIndicatorScoresByStudentIdDirect(studentId: Long): List<StudentIndicatorScore>

    @Query("DELETE FROM student_indicator_scores")
    suspend fun deleteAllIndicatorScores()

    // === GROUP SCORES ===
    @Query("SELECT * FROM group_scores ORDER BY id ASC")
    suspend fun getAllGroupScoresDirect(): List<GroupScore>

    @Query("SELECT * FROM group_scores WHERE assessmentId = :assessmentId")
    fun getGroupScoresByAssessment(assessmentId: Long): Flow<List<GroupScore>>

    @Query("SELECT * FROM group_scores WHERE groupId = :groupId")
    suspend fun getGroupScoresByGroupDirect(groupId: Long): List<GroupScore>

    @Query("SELECT COUNT(*) FROM group_scores WHERE groupId = :groupId")
    suspend fun getGroupScoreCountByGroupDirect(groupId: Long): Int

    @Query("SELECT * FROM group_scores WHERE assessmentId = :assessmentId AND groupId = :groupId LIMIT 1")
    suspend fun getGroupScoreDirect(assessmentId: Long, groupId: Long): GroupScore?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateGroupScore(score: GroupScore): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateGroupScores(scores: List<GroupScore>)

    @Query("DELETE FROM group_scores")
    suspend fun deleteAllGroupScores()

    // Count queries for Dashboard & Initialization guards
    @Query("SELECT COUNT(*) FROM classes")
    fun getClassCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM classes")
    suspend fun getClassCountDirect(): Int

    @Query("SELECT COUNT(*) FROM students")
    fun getTotalStudentCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM students")
    suspend fun getTotalStudentCountDirect(): Int

    @Query("SELECT COUNT(*) FROM assessments")
    fun getTotalAssessmentCount(): Flow<Int>
}
