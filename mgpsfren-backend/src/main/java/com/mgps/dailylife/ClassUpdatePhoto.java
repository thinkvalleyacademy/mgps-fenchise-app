package com.mgps.dailylife;

import jakarta.persistence.*;

import java.util.UUID;

@Entity
@Table(name = "class_update_photos")
public class ClassUpdatePhoto {
    @Id private UUID id;
    @Column(name = "update_id", nullable = false) private UUID updateId;
    @Column(name = "file_ref", nullable = false, length = 255) private String fileRef;
    @Column(nullable = false) private int position;

    protected ClassUpdatePhoto() {
    }

    public ClassUpdatePhoto(UUID updateId, String fileRef, int position) {
        this.id = UUID.randomUUID();
        this.updateId = updateId;
        this.fileRef = fileRef;
        this.position = position;
    }

    public UUID getId() { return id; }
    public UUID getUpdateId() { return updateId; }
    public String getFileRef() { return fileRef; }
    public int getPosition() { return position; }
}
