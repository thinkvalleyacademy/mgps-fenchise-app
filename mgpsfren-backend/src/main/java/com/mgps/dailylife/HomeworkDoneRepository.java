package com.mgps.dailylife;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface HomeworkDoneRepository extends JpaRepository<HomeworkDone, HomeworkDone.Key> {
    List<HomeworkDone> findByHomeworkIdIn(Collection<UUID> homeworkIds);
}
