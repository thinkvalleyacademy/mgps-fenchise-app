package com.mgps.curriculum.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

/** One period (P1..Pn) inside a day plan. Period count is not fixed. */
@Entity
@Table(name = "curriculum_periods")
public class CurriculumPeriod {

    @Id
    private UUID id;

    @Column(name = "day_plan_id", nullable = false)
    private UUID dayPlanId;

    @Column(name = "period_no", nullable = false)
    private Integer periodNo;

    @Column(nullable = false, length = 60)
    private String subject;

    @Column(name = "learning_domain", length = 60)
    private String learningDomain;

    @Column(nullable = false, length = 200)
    private String topic;

    @Column(columnDefinition = "TEXT")
    private String objective;

    @Column(columnDefinition = "TEXT")
    private String materials;

    /** Newline-separated steps. */
    @Column(name = "activity_steps", columnDefinition = "TEXT")
    private String activitySteps;

    @Column(columnDefinition = "TEXT")
    private String assessment;

    @Column(name = "video_url", length = 500)
    private String videoUrl;

    @Column(name = "duration_minutes")
    private Integer durationMinutes;

    @Column(nullable = false)
    private boolean done;

    /** HO = set by head office (locked at the branch), LOCAL = added by the school or a teacher. */
    @Column(nullable = false, length = 10)
    private String source = SOURCE_HO;

    public static final String SOURCE_HO = "HO";
    public static final String SOURCE_LOCAL = "LOCAL";

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public boolean isMandated() { return !SOURCE_LOCAL.equals(source); }

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getDayPlanId() { return dayPlanId; }
    public void setDayPlanId(UUID dayPlanId) { this.dayPlanId = dayPlanId; }
    public Integer getPeriodNo() { return periodNo; }
    public void setPeriodNo(Integer periodNo) { this.periodNo = periodNo; }
    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
    public String getLearningDomain() { return learningDomain; }
    public void setLearningDomain(String learningDomain) { this.learningDomain = learningDomain; }
    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }
    public String getObjective() { return objective; }
    public void setObjective(String objective) { this.objective = objective; }
    public String getMaterials() { return materials; }
    public void setMaterials(String materials) { this.materials = materials; }
    public String getActivitySteps() { return activitySteps; }
    public void setActivitySteps(String activitySteps) { this.activitySteps = activitySteps; }
    public String getAssessment() { return assessment; }
    public void setAssessment(String assessment) { this.assessment = assessment; }
    public String getVideoUrl() { return videoUrl; }
    public void setVideoUrl(String videoUrl) { this.videoUrl = videoUrl; }
    public Integer getDurationMinutes() { return durationMinutes; }
    public void setDurationMinutes(Integer durationMinutes) { this.durationMinutes = durationMinutes; }
    public boolean isDone() { return done; }
    public void setDone(boolean done) { this.done = done; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
