package com.mgps.examination.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** One skill area rating inside a progress report, e.g. "Language: Excellent". */
@Embeddable
public class SkillRating {

    @Column(name = "skill_area", nullable = false, length = 100)
    private String skillArea;

    @Column(name = "rating", nullable = false, length = 30)
    private String rating;

    @Column(name = "comment", columnDefinition = "TEXT")
    private String comment;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public SkillRating() {
    }

    public SkillRating(String skillArea, String rating, String comment, int sortOrder) {
        this.skillArea = skillArea;
        this.rating = rating;
        this.comment = comment;
        this.sortOrder = sortOrder;
    }

    public String getSkillArea() { return skillArea; }
    public void setSkillArea(String skillArea) { this.skillArea = skillArea; }
    public String getRating() { return rating; }
    public void setRating(String rating) { this.rating = rating; }
    public String getComment() { return comment; }
    public void setComment(String comment) { this.comment = comment; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
}
