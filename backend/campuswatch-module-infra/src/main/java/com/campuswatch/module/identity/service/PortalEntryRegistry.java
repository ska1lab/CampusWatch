package com.campuswatch.module.identity.service;

import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.module.identity.controller.vo.PortalEntryVO;
import java.util.List;

/**
 * Maps each single business role to its contract-frozen Web or Mobile portal entries.
 */
public final class PortalEntryRegistry {

    private static final List<PortalEntryVO> DUTY_ADMIN_ENTRIES =
            List.of(
                    new PortalEntryVO("WEB_WORKBENCH", "值班工作台", "WEB", "/"),
                    new PortalEntryVO("WEB_NOTICES", "预警与通知", "WEB", "/notices"),
                    new PortalEntryVO("WEB_INCIDENTS", "事件受理与处置", "WEB", "/incidents"),
                    new PortalEntryVO("WEB_KNOWLEDGE", "公开知识库", "WEB", "/knowledge"));

    private static final List<PortalEntryVO> STUDENT_STAFF_ENTRIES =
            List.of(
                    new PortalEntryVO("MOBILE_REPORT_CREATE", "安全上报", "MOBILE", "/pages/report/index"),
                    new PortalEntryVO("MOBILE_INBOX", "消息中心", "MOBILE", "/pages/inbox/index"),
                    new PortalEntryVO(
                            "MOBILE_KNOWLEDGE_QA", "安全知识问答", "MOBILE", "/pages/knowledge/index"));

    private static final List<PortalEntryVO> RESPONDER_ENTRIES =
            List.of(
                    new PortalEntryVO("MOBILE_MY_TASKS", "我的处置任务", "MOBILE", "/pages/tasks/index"),
                    new PortalEntryVO("MOBILE_INBOX", "消息中心", "MOBILE", "/pages/inbox/index"));

    private PortalEntryRegistry() {}

    public static List<PortalEntryVO> entriesFor(ActorRole role) {
        return switch (role) {
            case DUTY_ADMIN -> DUTY_ADMIN_ENTRIES;
            case STUDENT_STAFF -> STUDENT_STAFF_ENTRIES;
            case RESPONDER -> RESPONDER_ENTRIES;
        };
    }
}
