package com.campuswatch.module.incident.dal;

import com.campuswatch.module.incident.dal.dataobject.FeedbackAttachmentRow;
import com.campuswatch.module.incident.dal.dataobject.TaskFeedbackDO;
import com.campuswatch.module.incident.dal.dataobject.TaskFeedbackRow;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface TaskFeedbackMapper {

    @Insert(
            """
            INSERT INTO task_feedback (
                id, task_id, author_id, kind, submitted_at, content, assignment_version, task_version
            ) VALUES (
                #{id}, #{taskId}, #{authorId}, #{kind}, #{submittedAt}, #{content}, #{assignmentVersion}, #{taskVersion}
            )
            """)
    int insertFeedback(TaskFeedbackDO feedback);

    @Insert(
            """
            INSERT INTO feedback_attachment (feedback_id, asset_id, created_at)
            VALUES (#{feedbackId}, #{assetId}, #{createdAt})
            ON CONFLICT (feedback_id, asset_id) DO NOTHING
            """)
    int insertAttachmentIgnoreDuplicate(
            @Param("feedbackId") UUID feedbackId,
            @Param("assetId") UUID assetId,
            @Param("createdAt") Instant createdAt);

    @Select(
            """
            SELECT f.id AS feedback_id,
                   f.task_id,
                   f.author_id,
                   acc.display_name AS author_name,
                   f.kind,
                   f.submitted_at,
                   f.content,
                   f.assignment_version,
                   f.task_version
            FROM task_feedback f
            INNER JOIN account acc ON acc.id = f.author_id
            WHERE f.id = #{feedbackId}
            """)
    TaskFeedbackRow selectRowById(@Param("feedbackId") UUID feedbackId);

    @Select(
            """
            SELECT f.id AS feedback_id,
                   f.task_id,
                   f.author_id,
                   acc.display_name AS author_name,
                   f.kind,
                   f.submitted_at,
                   f.content,
                   f.assignment_version,
                   f.task_version
            FROM task_feedback f
            INNER JOIN account acc ON acc.id = f.author_id
            WHERE f.task_id = #{taskId}
            ORDER BY f.submitted_at ASC, f.id ASC
            """)
    List<TaskFeedbackRow> selectRowsByTaskId(@Param("taskId") UUID taskId);

    @Select(
            """
            SELECT id, task_id, author_id, kind, submitted_at, content, assignment_version, task_version
            FROM task_feedback
            WHERE task_id = #{taskId}
              AND kind = 'FINAL_RESULT'
              AND assignment_version = #{assignmentVersion}
            ORDER BY submitted_at DESC, id DESC
            LIMIT 1
            """)
    TaskFeedbackDO selectLatestFinalResultForAssignment(
            @Param("taskId") UUID taskId, @Param("assignmentVersion") long assignmentVersion);

    @Select(
            """
            SELECT fa.feedback_id,
                   a.id AS file_id,
                   a.original_filename,
                   a.media_type,
                   a.size,
                   fa.created_at
            FROM feedback_attachment fa
            INNER JOIN file_asset a ON a.id = fa.asset_id
            INNER JOIN task_feedback f ON f.id = fa.feedback_id
            WHERE f.task_id = #{taskId}
            ORDER BY fa.created_at ASC, fa.asset_id ASC
            """)
    List<FeedbackAttachmentRow> selectAttachmentsByTaskId(@Param("taskId") UUID taskId);

    @Select(
            """
            SELECT fa.feedback_id,
                   a.id AS file_id,
                   a.original_filename,
                   a.media_type,
                   a.size,
                   fa.created_at
            FROM feedback_attachment fa
            INNER JOIN file_asset a ON a.id = fa.asset_id
            WHERE fa.feedback_id = #{feedbackId}
            ORDER BY fa.created_at ASC, fa.asset_id ASC
            """)
    List<FeedbackAttachmentRow> selectAttachmentsByFeedbackId(@Param("feedbackId") UUID feedbackId);

    @Select(
            """
            SELECT DISTINCT inc.campus_id
            FROM feedback_attachment fa
            INNER JOIN task_feedback f ON f.id = fa.feedback_id
            INNER JOIN incident_task t ON t.id = f.task_id
            INNER JOIN incident inc ON inc.id = t.incident_id
            WHERE fa.asset_id = #{assetId}
            """)
    List<UUID> selectRelatedCampusIdsByAssetId(@Param("assetId") UUID assetId);

    @Select(
            """
            SELECT COUNT(*) > 0
            FROM feedback_attachment fa
            INNER JOIN task_feedback f ON f.id = fa.feedback_id
            INNER JOIN incident_task t ON t.id = f.task_id
            WHERE fa.asset_id = #{assetId}
              AND t.current_assignee_id = #{assigneeId}
            """)
    boolean existsTaskAssignedToResponderForAsset(
            @Param("assetId") UUID assetId, @Param("assigneeId") UUID assigneeId);
}
