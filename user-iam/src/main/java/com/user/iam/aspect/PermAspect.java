package com.user.iam.aspect;

import com.user.common.context.UserContext;
import com.user.common.exception.BizException;
import com.user.common.result.ResultCode;
import com.user.iam.annotation.RequiresPerm;
import com.user.iam.user.service.PermCacheService;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

/**
 * 接口级权限校验：
 * ① ph 摘要不一致（管理员改过权限）→ 10011 要求换新 token；
 * ② 权限判定：Redis 优先，miss 回源。
 */
@Aspect
@Component
@RequiredArgsConstructor
public class PermAspect {

    private final PermCacheService permCacheService;

    @Around("@annotation(perm)")
    public Object check(ProceedingJoinPoint pjp, RequiresPerm perm) throws Throwable {
        Long userId = UserContext.get();
        if (userId == null) {
            throw new BizException(ResultCode.UNAUTHORIZED);
        }
        String tokenPh = UserContext.getPermHash();
        if (tokenPh != null && !tokenPh.isEmpty()
                && !permCacheService.permHashOf(userId).equals(tokenPh)) {
            throw new BizException(ResultCode.PERM_CHANGED);
        }
        if (!permCacheService.permsOf(userId).contains(perm.value())) {
            throw new BizException(ResultCode.FORBIDDEN);
        }
        return pjp.proceed();
    }
}
