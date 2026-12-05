package com.campuswatch.module.notice.dal;

import com.campuswatch.module.notice.dal.dataobject.NoticeDO;
import com.campuswatch.module.notice.dal.dataobject.NoticeListRow;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface NoticeMapper {

    @Insert(
            """
            INSERT INTO notice (id, kind, title, issued_by, first_published_at, version)
            VALUES (#{id}, #{kind}, #{title}, #{issuedBy}, #{firstPublishedAt}, #{version})
            """)
    int insertNotice(NoticeDO notice);

    @Select(
            """
            SELECT id, kind, title, issued_by, first_published_at, version
            FROM notice
            WHERE id = #{id}
            """)
    NoticeDO selectById(@Param("id") UUID id);

    @Select("SELECT * FROM notice WHERE id = #{id} FOR UPDATE")
    NoticeDO selectByIdForUpdate(@Param("id") UUID id);

    @Update("UPDATE notice SET version = version + 1 WHERE id = #{id} AND version = #{version}")
    int bumpVersion(@Param("id") UUID id, @Param("version") long version);

    @Select(
            """
            SELECT n.id AS notice_id,
                   n.kind,
                   n.title,
                   n.issued_by,
                   a.display_name AS issued_by_name,
                   n.first_published_at,
                   n.version
            FROM notice n
            INNER JOIN account a ON a.id = n.issued_by
            WHERE n.id = #{id}
            """)
    NoticeListRow selectHeaderById(@Param("id") UUID id);

    @Select(
            """
            <script>
            SELECT n.id AS notice_id,
                   n.kind,
                   n.title,
                   n.issued_by,
                   issuer.display_name AS issued_by_name,
                   n.first_published_at,
                   n.version,
                   latest.id AS latest_delivery_id,
                   latest.seq AS latest_seq,
                   latest.kind AS latest_delivery_kind,
                   latest.needs_ack,
                   latest.audience_rule::text AS audience_rule,
                   (SELECT COUNT(*) FROM notice_recipient nr WHERE nr.delivery_id = latest.id) AS total_recipients,
                   (SELECT COUNT(*) FROM notice_recipient nr WHERE nr.delivery_id = latest.id AND nr.read_at IS NOT NULL) AS read_count,
                   (SELECT COUNT(*) FROM notice_recipient nr WHERE nr.delivery_id = latest.id AND nr.acknowledged_at IS NOT NULL) AS acknowledged_count
            FROM notice n
            INNER JOIN account issuer ON issuer.id = n.issued_by
            INNER JOIN notice_delivery init_d ON init_d.notice_id = n.id AND init_d.kind = 'INITIAL'
            INNER JOIN LATERAL (
                SELECT d.id, d.seq, d.kind, d.needs_ack, d.audience_rule
                FROM notice_delivery d
                WHERE d.notice_id = n.id
                ORDER BY d.seq DESC, d.id DESC
                LIMIT 1
            ) latest ON TRUE
            WHERE EXISTS (
                SELECT 1
                FROM jsonb_array_elements_text(init_d.audience_rule -> 'campusIds') AS cid
                WHERE cid IN
                <foreach item="campusId" collection="campusIdStrings" open="(" separator="," close=")">
                    #{campusId}
                </foreach>
            )
            <if test="kind != null and kind != ''">
              AND n.kind = #{kind}
            </if>
            ORDER BY n.first_published_at DESC, n.id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<NoticeListRow> selectVisibleNoticeList(
            @Param("campusIdStrings") Collection<String> campusIdStrings,
            @Param("kind") String kind,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @Select(
            """
            <script>
            SELECT COUNT(*)
            FROM notice n
            INNER JOIN notice_delivery init_d ON init_d.notice_id = n.id AND init_d.kind = 'INITIAL'
            WHERE EXISTS (
                SELECT 1
                FROM jsonb_array_elements_text(init_d.audience_rule -> 'campusIds') AS cid
                WHERE cid IN
                <foreach item="campusId" collection="campusIdStrings" open="(" separator="," close=")">
                    #{campusId}
                </foreach>
            )
            <if test="kind != null and kind != ''">
              AND n.kind = #{kind}
            </if>
            </script>
            """)
    long countVisibleNotices(
            @Param("campusIdStrings") Collection<String> campusIdStrings,
            @Param("kind") String kind);
}
