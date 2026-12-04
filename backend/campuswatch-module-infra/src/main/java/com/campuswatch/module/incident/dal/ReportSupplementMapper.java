package com.campuswatch.module.incident.dal;

import com.campuswatch.module.incident.dal.dataobject.ReportSupplementDO;
import com.campuswatch.module.incident.dal.dataobject.ReportSupplementRow;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ReportSupplementMapper {

    @Insert(
            """
            INSERT INTO report_supplement (id, report_id, author_id, content, created_at)
            VALUES (#{id}, #{reportId}, #{authorId}, #{content}, #{createdAt})
            """)
    int insertSupplement(ReportSupplementDO supplement);

    @Select(
            """
            SELECT rs.id AS supplement_id,
                   rs.report_id,
                   rs.author_id,
                   a.display_name AS author_name,
                   rs.content,
                   rs.created_at
            FROM report_supplement rs
            INNER JOIN account a ON a.id = rs.author_id
            WHERE rs.report_id = #{reportId}
            ORDER BY rs.created_at ASC, rs.id ASC
            """)
    List<ReportSupplementRow> selectByReportId(@Param("reportId") UUID reportId);

    @Select(
            """
            <script>
            SELECT rs.id AS supplement_id,
                   rs.report_id,
                   rs.author_id,
                   a.display_name AS author_name,
                   rs.content,
                   rs.created_at
            FROM report_supplement rs
            INNER JOIN account a ON a.id = rs.author_id
            WHERE rs.report_id IN
            <foreach item="rid" collection="reportIds" open="(" separator="," close=")">
                #{rid}
            </foreach>
            ORDER BY rs.created_at ASC, rs.id ASC
            </script>
            """)
    List<ReportSupplementRow> selectByReportIds(@Param("reportIds") Collection<UUID> reportIds);
}
