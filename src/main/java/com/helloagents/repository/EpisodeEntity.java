package com.helloagents.repository;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 情景事件实体 — MyBatis-Plus 注解映射到 MySQL episodes 表。
 */
@Data
@TableName("episodes")
public class EpisodeEntity {

    @TableId(type = IdType.INPUT)
    private String id;

    private String content;

    private Double importance;

    @TableField("session_id")
    private String sessionId;

    private String timestamp;

    private String metadata;

    @TableField("created_at")
    private LocalDateTime createdAt;

    public EpisodeEntity() {}
}
