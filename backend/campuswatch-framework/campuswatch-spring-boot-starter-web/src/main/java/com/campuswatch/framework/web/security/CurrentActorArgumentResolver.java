package com.campuswatch.framework.web.security;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Resolves {@link CurrentActor}-annotated controller parameters from the authenticated request.
 */
public class CurrentActorArgumentResolver implements HandlerMethodArgumentResolver {

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.hasParameterAnnotation(CurrentActor.class)
                && AuthenticatedActor.class.isAssignableFrom(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(
            MethodParameter parameter,
            ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest,
            WebDataBinderFactory binderFactory) {
        HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
        if (request == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        Object attr = request.getAttribute(BearerSessionFilter.ACTOR_ATTRIBUTE);
        if (attr instanceof AuthenticatedActor actor) {
            return actor;
        }
        throw BizException.unauthenticated("会话已失效或未登录，请重新登录");
    }
}
