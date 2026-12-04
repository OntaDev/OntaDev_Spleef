package com.ontadev.spleef.progress;

import com.ontadev.libs.orm.annotation.entity.Column;
import com.ontadev.libs.orm.annotation.entity.Entity;
import com.ontadev.libs.orm.annotation.entity.Id;
import com.ontadev.libs.orm.annotation.entity.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

@NoArgsConstructor
@AllArgsConstructor(access = AccessLevel.PACKAGE)
@Getter(AccessLevel.PACKAGE)
@Accessors(fluent = true)
@Entity
@Table("spleef_progress")
public class MatchProgressEntry {
    @Id
    @Column(length = 40)
    private String id;

    @Column(type = "TEXT", nullable = false)
    private String data;

}
