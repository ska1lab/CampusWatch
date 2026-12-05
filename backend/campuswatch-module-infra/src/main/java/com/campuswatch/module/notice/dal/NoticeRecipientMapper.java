package com.campuswatch.module.notice.dal;

import com.campuswatch.module.notice.dal.dataobject.InboxItemRow;
import com.campuswatch.module.notice.dal.dataobject.NoticeRecipientDO;
import com.campuswatch.module.notice.dal.dataobject.RecipientReceiptRow;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface NoticeRecipientMapper {

    @Insert(
            """
            INSERT INTO notice_recipient (
                delivery_id, account_id, campus_at_publish, role_at_publish, read_at, acknowledged_at
            ) VALUES (
                #{deliveryId}, #{accountId}, #{campusAtPublish}, #{roleAtPublish}, #{readAt}, #{acknowledgedAt}
            )
            """)
    int insertRecipient(NoticeRecipientDO recipient);

    @Insert("""
            INSERT INTO notice_recipient (delivery_id, account_id, campus_at_publish, role_at_publish)
            SELECT #{newDeliveryId}, account_id, campus_at_publish, role_at_publish
            FROM notice_recipient WHERE delivery_id = #{initialDeliveryId}
            """)
    int copyInitialRecipients(@Param("initialDeliveryId") UUID initialDeliveryId,
            @Param("newDeliveryId") UUID newDeliveryId);

    @Select(
            """
            <script>
            SELECT nr.account_id,
                   a.login,
                   a.display_name,
                   nr.campus_at_publish,
                   c.code AS campus_code,
                   c.name AS campus_name,
                   nr.role_at_publish,
                   nr.read_at,
                   nr.acknowledged_at
            FROM notice_recipient nr
            INNER JOIN account a ON a.id = nr.account_id
            INNER JOIN campus c ON c.id = nr.campus_at_publish
            WHERE nr.delivery_id = #{deliveryId}
              AND nr.campus_at_publish IN
              <foreach item="campusId" collection="campusIds" open="(" separator="," close=")">
                  #{campusId}
              </foreach>
              <choose>
                <when test="status == 'UNREAD'">
                  AND nr.read_at IS NULL
                </when>
                <when test="status == 'READ_UNACKED'">
                  AND nr.read_at IS NOT NULL AND nr.acknowledged_at IS NULL
                </when>
                <when test="status == 'ACKNOWLEDGED'">
                  AND nr.acknowledged_at IS NOT NULL
                </when>
              </choose>
            ORDER BY a.login ASC, a.id ASC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<RecipientReceiptRow> selectRecipientPage(
            @Param("deliveryId") UUID deliveryId,
            @Param("campusIds") Collection<UUID> campusIds,
            @Param("status") String status,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @Select(
            """
            <script>
            SELECT COUNT(*)
            FROM notice_recipient nr
            WHERE nr.delivery_id = #{deliveryId}
              AND nr.campus_at_publish IN
              <foreach item="campusId" collection="campusIds" open="(" separator="," close=")">
                  #{campusId}
              </foreach>
              <choose>
                <when test="status == 'UNREAD'">
                  AND nr.read_at IS NULL
                </when>
                <when test="status == 'READ_UNACKED'">
                  AND nr.read_at IS NOT NULL AND nr.acknowledged_at IS NULL
                </when>
                <when test="status == 'ACKNOWLEDGED'">
                  AND nr.acknowledged_at IS NOT NULL
                </when>
              </choose>
            </script>
            """)
    long countRecipientPage(
            @Param("deliveryId") UUID deliveryId,
            @Param("campusIds") Collection<UUID> campusIds,
            @Param("status") String status);

    @Select(
            """
            <script>
            SELECT nr.delivery_id,
                   d.notice_id,
                   n.kind AS notice_kind,
                   d.kind AS delivery_kind,
                   d.seq,
                   d.title,
                   d.body,
                   d.needs_ack,
                   d.published_at,
                   pub.display_name AS published_by_name,
                   nr.campus_at_publish,
                   c.name AS campus_name,
                   nr.role_at_publish,
                   nr.read_at,
                   nr.acknowledged_at
            FROM notice_recipient nr
            INNER JOIN notice_delivery d ON d.id = nr.delivery_id
            INNER JOIN notice n ON n.id = d.notice_id
            INNER JOIN account pub ON pub.id = d.published_by
            INNER JOIN campus c ON c.id = nr.campus_at_publish
            WHERE nr.account_id = #{accountId}
              <choose>
                <when test="status == 'UNREAD'">
                  AND nr.read_at IS NULL
                </when>
                <when test="status == 'NEEDS_ACK'">
                  AND d.needs_ack = TRUE AND nr.acknowledged_at IS NULL
                </when>
                <when test="status == 'ACKNOWLEDGED'">
                  AND nr.acknowledged_at IS NOT NULL
                </when>
              </choose>
            ORDER BY d.published_at DESC, nr.delivery_id DESC
            LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<InboxItemRow> selectInboxPage(
            @Param("accountId") UUID accountId,
            @Param("status") String status,
            @Param("limit") int limit,
            @Param("offset") int offset);

    @Select(
            """
            <script>
            SELECT COUNT(*)
            FROM notice_recipient nr
            INNER JOIN notice_delivery d ON d.id = nr.delivery_id
            WHERE nr.account_id = #{accountId}
              <choose>
                <when test="status == 'UNREAD'">
                  AND nr.read_at IS NULL
                </when>
                <when test="status == 'NEEDS_ACK'">
                  AND d.needs_ack = TRUE AND nr.acknowledged_at IS NULL
                </when>
                <when test="status == 'ACKNOWLEDGED'">
                  AND nr.acknowledged_at IS NOT NULL
                </when>
              </choose>
            </script>
            """)
    long countInboxPage(@Param("accountId") UUID accountId, @Param("status") String status);

    @Select(
            """
            SELECT COUNT(*)
            FROM notice_recipient nr
            WHERE nr.account_id = #{accountId}
              AND nr.read_at IS NULL
            """)
    long countInboxUnread(@Param("accountId") UUID accountId);

    @Select(
            """
            SELECT COUNT(*)
            FROM notice_recipient nr
            INNER JOIN notice_delivery d ON d.id = nr.delivery_id
            WHERE nr.account_id = #{accountId}
              AND d.needs_ack = TRUE
              AND nr.acknowledged_at IS NULL
            """)
    long countInboxPendingAck(@Param("accountId") UUID accountId);

    @Select(
            """
            SELECT nr.delivery_id,
                   d.notice_id,
                   n.kind AS notice_kind,
                   d.kind AS delivery_kind,
                   d.seq,
                   d.title,
                   d.body,
                   d.needs_ack,
                   d.published_at,
                   pub.display_name AS published_by_name,
                   nr.campus_at_publish,
                   c.name AS campus_name,
                   nr.role_at_publish,
                   nr.read_at,
                   nr.acknowledged_at
            FROM notice_recipient nr
            INNER JOIN notice_delivery d ON d.id = nr.delivery_id
            INNER JOIN notice n ON n.id = d.notice_id
            INNER JOIN account pub ON pub.id = d.published_by
            INNER JOIN campus c ON c.id = nr.campus_at_publish
            WHERE nr.delivery_id = #{deliveryId}
              AND nr.account_id = #{accountId}
            """)
    InboxItemRow selectInboxDetail(
            @Param("deliveryId") UUID deliveryId, @Param("accountId") UUID accountId);

    @Update(
            """
            UPDATE notice_recipient
            SET read_at = COALESCE(read_at, #{readAt})
            WHERE delivery_id = #{deliveryId}
              AND account_id = #{accountId}
            """)
    int markReadFirstTime(
            @Param("deliveryId") UUID deliveryId,
            @Param("accountId") UUID accountId,
            @Param("readAt") Instant readAt);

    @Update(
            """
            UPDATE notice_recipient
            SET acknowledged_at = COALESCE(acknowledged_at, #{acknowledgedAt})
            WHERE delivery_id = #{deliveryId}
              AND account_id = #{accountId}
            """)
    int markAcknowledgedFirstTime(
            @Param("deliveryId") UUID deliveryId,
            @Param("accountId") UUID accountId,
            @Param("acknowledgedAt") Instant acknowledgedAt);
}
