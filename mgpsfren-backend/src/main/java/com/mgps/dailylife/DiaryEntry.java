package com.mgps.dailylife;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.UUID;

/** One child's day at school, written by the class teacher: mood, meals, nap, health, a note and an optional photo. */
@Entity
@Table(name = "daily_diary")
public class DiaryEntry {
    @Id private UUID id;
    @Column(name = "school_id", nullable = false) private UUID schoolId;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "class_id") private UUID classId;
    @Column(name = "diary_date", nullable = false) private LocalDate diaryDate;
    @Column(length = 20) private String mood;
    @Column(length = 10) private String breakfast;
    @Column(length = 10) private String lunch;
    @Column(length = 10) private String snack;
    @Column(name = "nap_from") private LocalTime napFrom;
    @Column(name = "nap_to") private LocalTime napTo;
    @Column(name = "nap_note", length = 200) private String napNote;
    @Column(precision = 4, scale = 1) private BigDecimal temperature;
    @Column(length = 300) private String medicine;
    @Column(name = "health_note", length = 500) private String healthNote;
    @Column(name = "teacher_note", columnDefinition = "TEXT") private String teacherNote;
    @Column(name = "photo_ref", length = 255) private String photoRef;
    @Column(name = "created_by") private UUID createdBy;
    @Column(name = "updated_by") private UUID updatedBy;
    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private LocalDateTime createdAt;
    @UpdateTimestamp @Column(name = "updated_at") private LocalDateTime updatedAt;

    protected DiaryEntry() {
    }

    public DiaryEntry(UUID schoolId, UUID studentId, UUID classId, LocalDate date, UUID by) {
        this.id = UUID.randomUUID();
        this.schoolId = schoolId;
        this.studentId = studentId;
        this.classId = classId;
        this.diaryDate = date;
        this.createdBy = by;
    }

    void fill(DailyDtos.DiaryInput in, UUID by) {
        mood = in.mood();
        breakfast = in.breakfast();
        lunch = in.lunch();
        snack = in.snack();
        napFrom = in.napFrom();
        napTo = in.napTo();
        napNote = in.napNote();
        temperature = in.temperature();
        medicine = in.medicine();
        healthNote = in.healthNote();
        teacherNote = in.teacherNote();
        updatedBy = by;
    }

    boolean isEmpty() {
        return mood == null && breakfast == null && lunch == null && snack == null && napFrom == null && napTo == null
            && napNote == null && temperature == null && medicine == null && healthNote == null && teacherNote == null && photoRef == null;
    }

    public UUID getId() { return id; }
    public UUID getSchoolId() { return schoolId; }
    public UUID getStudentId() { return studentId; }
    public UUID getClassId() { return classId; }
    public LocalDate getDiaryDate() { return diaryDate; }
    public String getMood() { return mood; }
    public String getBreakfast() { return breakfast; }
    public String getLunch() { return lunch; }
    public String getSnack() { return snack; }
    public LocalTime getNapFrom() { return napFrom; }
    public LocalTime getNapTo() { return napTo; }
    public String getNapNote() { return napNote; }
    public BigDecimal getTemperature() { return temperature; }
    public String getMedicine() { return medicine; }
    public String getHealthNote() { return healthNote; }
    public String getTeacherNote() { return teacherNote; }
    public String getPhotoRef() { return photoRef; }
    public void setPhotoRef(String photoRef) { this.photoRef = photoRef; }
    public LocalDateTime getUpdatedAt() { return updatedAt != null ? updatedAt : createdAt; }
}
