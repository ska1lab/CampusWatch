package com.campuswatch.module.incident.dal;

import com.campuswatch.module.incident.dal.dataobject.TaskReviewDO;
import com.campuswatch.module.incident.dal.dataobject.TaskReviewRow;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface TaskReviewMapper {

    @Insert(
            """
            INSERT INTO task_review (
                id, task_id, feedback_id, admin_id, result, reason, reviewed_at
            ) VALUES (
                #{id}, #{taskId}, #{feedbackId}, #{adminId}, #{result}, #{reason}, #{reviewedAt}
            )
            """)
    int insertReview(TaskReviewDO review);

    @Select(
            """
            SELECT r.id AS review_id,
                   r.task_id,
                   r.feedback_id,
                   r.admin_id,
                   acc.display_name AS admin_name,
                   r.result,
                   r.reason,
                   r.reviewed_at
            FROM task_review r
            INNER JOIN account acc ON acc.id = r.admin_id
            WHERE r.id = #{reviewId}
            """)
    TaskReviewRow selectRowById(@Param("reviewId") UUID reviewId);

    @Select(
            """
            SELECT r.id AS review_id,
                   r.task_id,
                   r.feedback_id,
                   r.admin_id,
                   acc.display_name AS admin_name,
                   r.result,
                   r.reason,
                   r.reviewed_at
            FROM task_review r
            INNER JOIN account acc ON acc.id = r.admin_id
            WHERE r.feedback_id = #{feedbackId}
            """)
    TaskReviewRow selectRowByFeedbackId(@Param("feedbackId") UUID feedbackId);

    @Select(
            """
            SELECT r.id AS review_id,
                   r.task_id,
                   r.feedback_id,
                   r.admin_id,
                   acc.display_name AS admin_name,
                   r.result,
                   r.reason,
                   r.reviewed_at
            FROM task_review r
            INNER JOIN account acc ON acc.id = r.admin_id
            WHERE r.task_id = #{taskId}
            ORDER BY r.reviewed_at ASC, r.id ASC
            """)
    List<TaskReviewRow> selectRowsByTaskId(@Param("taskId") UUID taskId);
}
