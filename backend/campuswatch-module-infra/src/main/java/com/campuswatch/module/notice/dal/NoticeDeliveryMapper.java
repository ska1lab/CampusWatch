package com.campuswatch.module.notice.dal;

import com.campuswatch.module.notice.dal.dataobject.DeliverySummaryRow;
import com.campuswatch.module.notice.dal.dataobject.NoticeDeliveryDO;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface NoticeDeliveryMapper {

    @Insert(
            """
            INSERT INTO notice_delivery (
                id, notice_id, seq, kind, parent_delivery_id, title, body,
                audience_rule, needs_ack, confirmation_id, published_by, published_at
            ) VALUES (
                #{id}, #{noticeId}, #{seq}, #{kind}, #{parentDeliveryId}, #{title}, #{body},
                CAST(#{audienceRule} AS jsonb), #{needsAck}, #{confirmationId}, #{publishedBy}, #{publishedAt}
            )
            """)
    int insertDelivery(NoticeDeliveryDO delivery);

    @Select(
            """
            SELECT d.id AS delivery_id,
                   d.notice_id,
                   d.seq,
                   d.kind,
                   d.parent_delivery_id,
                   d.title,
                   d.body,
                   d.audience_rule::text AS audience_rule,
                   d.needs_ack,
                   d.confirmation_id,
                   d.published_by,
                   pub.display_name AS published_by_name,
                   d.published_at,
                   (SELECT COUNT(*) FROM notice_recipient nr WHERE nr.delivery_id = d.id) AS total_recipients,
                   (SELECT COUNT(*) FROM notice_recipient nr WHERE nr.delivery_id = d.id AND nr.read_at IS NOT NULL) AS read_count,
                   (SELECT COUNT(*) FROM notice_recipient nr WHERE nr.delivery_id = d.id AND nr.acknowledged_at IS NOT NULL) AS acknowledged_count
            FROM notice_delivery d
            INNER JOIN account pub ON pub.id = d.published_by
            WHERE d.notice_id = #{noticeId}
            ORDER BY d.seq DESC, d.id DESC
            """)
    List<DeliverySummaryRow> selectSummariesByNoticeId(@Param("noticeId") UUID noticeId);

    @Select(
            """
            SELECT d.id AS delivery_id,
                   d.notice_id,
                   d.seq,
                   d.kind,
                   d.parent_delivery_id,
                   d.title,
                   d.body,
                   d.audience_rule::text AS audience_rule,
                   d.needs_ack,
                   d.confirmation_id,
                   d.published_by,
                   pub.display_name AS published_by_name,
                   d.published_at,
                   (SELECT COUNT(*) FROM notice_recipient nr WHERE nr.delivery_id = d.id) AS total_recipients,
                   (SELECT COUNT(*) FROM notice_recipient nr WHERE nr.delivery_id = d.id AND nr.read_at IS NOT NULL) AS read_count,
                   (SELECT COUNT(*) FROM notice_recipient nr WHERE nr.delivery_id = d.id AND nr.acknowledged_at IS NOT NULL) AS acknowledged_count
            FROM notice_delivery d
            INNER JOIN account pub ON pub.id = d.published_by
            WHERE d.id = #{deliveryId}
            """)
    DeliverySummaryRow selectSummaryByDeliveryId(@Param("deliveryId") UUID deliveryId);

    @Select(
            """
            SELECT d.id AS delivery_id,
                   d.notice_id,
                   d.seq,
                   d.kind,
                   d.parent_delivery_id,
                   d.title,
                   d.body,
                   d.audience_rule::text AS audience_rule,
                   d.needs_ack,
                   d.confirmation_id,
                   d.published_by,
                   pub.display_name AS published_by_name,
                   d.published_at,
                   (SELECT COUNT(*) FROM notice_recipient nr WHERE nr.delivery_id = d.id) AS total_recipients,
                   (SELECT COUNT(*) FROM notice_recipient nr WHERE nr.delivery_id = d.id AND nr.read_at IS NOT NULL) AS read_count,
                   (SELECT COUNT(*) FROM notice_recipient nr WHERE nr.delivery_id = d.id AND nr.acknowledged_at IS NOT NULL) AS acknowledged_count
            FROM notice_delivery d
            INNER JOIN account pub ON pub.id = d.published_by
            WHERE d.notice_id = #{noticeId}
              AND d.id = #{deliveryId}
            """)
    DeliverySummaryRow selectSummaryByNoticeAndDeliveryId(
            @Param("noticeId") UUID noticeId, @Param("deliveryId") UUID deliveryId);
}
