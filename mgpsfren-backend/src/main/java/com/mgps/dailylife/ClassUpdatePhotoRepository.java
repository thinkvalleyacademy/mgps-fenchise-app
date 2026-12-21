package com.mgps.dailylife;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ClassUpdatePhotoRepository extends JpaRepository<ClassUpdatePhoto, UUID> {
    List<ClassUpdatePhoto> findByUpdateIdInOrderByPosition(Collection<UUID> updateIds);
    List<ClassUpdatePhoto> findByUpdateId(UUID updateId);
}
