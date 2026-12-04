package com.ontadev.spleef.progress;

import com.ontadev.libs.orm.OrmRepository;
import com.ontadev.libs.orm.annotation.Query;
import java.util.List;

public interface MatchProgressRepository extends OrmRepository<MatchProgressEntry, String> {
    @Query("SELECT id, data FROM spleef_progress")
    List<MatchProgressEntry> findAll();
}
