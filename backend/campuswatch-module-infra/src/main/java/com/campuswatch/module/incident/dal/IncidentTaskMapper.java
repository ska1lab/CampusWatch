package com.campuswatch.module.incident.dal;

import com.campuswatch.module.incident.dal.dataobject.IncidentTaskDO;
import com.campuswatch.module.incident.dal.dataobject.TaskViewRow;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface IncidentTaskMapper {

    @Insert(
            """
            INSERT INTO incident_task (
                id, incident_id, requirement_id, title, current_assignee_id,
                status, acceptance_criteria, dispatched_at, dispatched_by,
                version, source_draft_item_id, dispatch_confirmation_id,
                cancel_confirmation_id, replaces_task_id, updated_at
            ) VALUES (
                #{id}, #{incidentId}, #{requirementId}, #{title}, #{currentAssigneeId},
                #{status}, #{acceptanceCriteria}, #{dispatchedAt}, #{dispatchedBy},
                #{version}, #{sourceDraftItemId}, #{dispatchConfirmationId},
                #{cancelConfirmationId}, #{replacesTaskId}, #{updatedAt}
            )
            """)
    int insertTask(IncidentTaskDO task);

    @Select(
            """
            SELECT t.id AS task_id,
                   t.incident_id,
                   t.requirement_id,
                   inc.campus_id,
                   c.code AS campus_code,
                   c.name AS campus_name,
                   ir.location AS incident_location_summary,
                   inc.phase AS incident_phase,
                   inc.current_risk AS incident_risk,
                   pw.title AS primary_warning_title,
                   inc.accepted_at AS incident_accepted_at,
                   t.title,
                   req.description AS requirement_description,
                   req.required,
                   t.current_assignee_id,
                   assignee.login AS current_assignee_login,
                   assignee.display_name AS current_assignee_name,
                   t.status,
                   t.acceptance_criteria,
                   t.source_draft_item_id,
                   t.dispatch_confirmation_id,
                   t.dispatched_by,
                   dispatcher.display_name AS dispatched_by_name,
                   t.dispatched_at,
                   t.version
            FROM incident_task t
            INNER JOIN incident inc ON inc.id = t.incident_id
            INNER JOIN campus c ON c.id = inc.campus_id
            INNER JOIN incident_requirement req ON req.id = t.requirement_id
            INNER JOIN account assignee ON assignee.id = t.current_assignee_id
            INNER JOIN account dispatcher ON dispatcher.id = t.dispatched_by
            LEFT JOIN incident_report ir ON ir.id = inc.intake_report_id
            LEFT JOIN notice pw ON pw.id = inc.primary_warning_id
            WHERE t.id = #{taskId}
            """)
    TaskViewRow selectTaskViewById(@Param("taskId") UUID taskId);

    @Select(
            """
            SELECT t.id AS task_id,
                   t.incident_id,
                   t.requirement_id,
                   inc.campus_id,
                   c.code AS campus_code,
                   c.name AS campus_name,
                   ir.location AS incident_location_summary,
                   inc.phase AS incident_phase,
                   inc.current_risk AS incident_risk,
                   pw.title AS primary_warning_title,
                   inc.accepted_at AS incident_accepted_at,
                   t.title,
                   req.description AS requirement_description,
                   req.required,
                   t.current_assignee_id,
                   assignee.login AS current_assignee_login,
                   assignee.display_name AS current_assignee_name,
                   t.status,
                   t.acceptance_criteria,
                   t.source_draft_item_id,
                   t.dispatch_confirmation_id,
                   t.dispatched_by,
                   dispatcher.display_name AS dispatched_by_name,
                   t.dispatched_at,
                   t.version
            FROM incident_task t
            INNER JOIN incident inc ON inc.id = t.incident_id
            INNER JOIN campus c ON c.id = inc.campus_id
            INNER JOIN incident_requirement req ON req.id = t.requirement_id
            INNER JOIN account assignee ON assignee.id = t.current_assignee_id
            INNER JOIN account dispatcher ON dispatcher.id = t.dispatched_by
            LEFT JOIN incident_report ir ON ir.id = inc.intake_report_id
            LEFT JOIN notice pw ON pw.id = inc.primary_warning_id
            WHERE t.dispatch_confirmation_id = #{confirmationId}
            ORDER BY t.dispatched_at ASC, t.source_draft_item_id ASC, t.id ASC
            """)
    List<TaskViewRow> selectTasksByConfirmationId(@Param("confirmationId") UUID confirmationId);

    @Select(
            """
            <script>
            SELECT t.id AS task_id,
                   t.incident_id,
                   t.requirement_id,
                   inc.campus_id,
                   c.code AS campus_code,
                   c.name AS campus_name,
                   ir.location AS incident_location_summary,
                   inc.phase AS incident_phase,
                   inc.current_risk AS incident_risk,
                   pw.title AS primary_warning_title,
                   inc.accepted_at AS incident_accepted_at,
                   t.title,
                   req.description AS requirement_description,
                   req.required,
                   t.current_assignee_id,
                   assignee.login AS current_assignee_login,
                   assignee.display_name AS current_assignee_name,
                   t.status,
                   t.acceptance_criteria,
                   t.source_draft_item_id,
                   t.dispatch_confirmation_id,
                   t.dispatched_by,
                   dispatcher.display_name AS dispatched_by_name,
                   t.dispatched_at,
                   t.version
            FROM incident_task t
            INNER JOIN incident inc ON inc.id = t.incident_id
            INNER JOIN campus c ON c.id = inc.campus_id
            INNER JOIN incident_requirement req ON req.id = t.requirement_id
            INNER JOIN account assignee ON assignee.id = t.current_assignee_id
            INNER JOIN account dispatcher ON dispatcher.id = t.dispatched_by
            LEFT JOIN incident_report ir ON ir.id = inc.intake_report_id
            LEFT JOIN notice pw ON pw.id = inc.primary_warning_id
            <where>
              <if test="campusIds != null and !campusIds.isEmpty()">
                AND inc.campus_id IN
                <foreach item="cid" collection="campusIds" open="(" separator="," close=")">
                  #{cid}
                </foreach>
              </if>
              <if test="incidentId != null">
                AND t.incident_id = #{incidentId}
              </if>
              <if test="assigneeId != null">
                AND t.current_assignee_id = #{assigneeId}
              </if>
              <if test="status != null">
                AND t.status = #{status}
              </if>
            </where>
            ORDER BY t.dispatched_at DESC, t.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<TaskViewRow> selectTaskPage(
            @Param("campusIds") Collection<UUID> campusIds,
            @Param("incidentId") UUID incidentId,
            @Param("assigneeId") UUID assigneeId,
            @Param("status") String status,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @Select(
            """
            <script>
            SELECT COUNT(*)
            FROM incident_task t
            INNER JOIN incident inc ON inc.id = t.incident_id
            <where>
              <if test="campusIds != null and !campusIds.isEmpty()">
                AND inc.campus_id IN
                <foreach item="cid" collection="campusIds" open="(" separator="," close=")">
                  #{cid}
                </foreach>
              </if>
              <if test="incidentId != null">
                AND t.incident_id = #{incidentId}
              </if>
              <if test="assigneeId != null">
                AND t.current_assignee_id = #{assigneeId}
              </if>
              <if test="status != null">
                AND t.status = #{status}
              </if>
            </where>
            </script>
            """)
    long countTaskPage(
            @Param("campusIds") Collection<UUID> campusIds,
            @Param("incidentId") UUID incidentId,
            @Param("assigneeId") UUID assigneeId,
            @Param("status") String status);

    @Select(
            """
            SELECT COUNT(*) > 0
            FROM incident_task
            WHERE incident_id = #{incidentId}
              AND current_assignee_id = #{assigneeId}
              AND status <> 'CANCELLED'
            """)
    boolean existsActiveTaskForIncidentAndAssignee(
            @Param("incidentId") UUID incidentId, @Param("assigneeId") UUID assigneeId);
}
