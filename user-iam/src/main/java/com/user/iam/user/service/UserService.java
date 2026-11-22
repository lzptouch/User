package com.user.iam.user.service;

import com.user.iam.user.dto.*;
import com.user.common.result.PageResult;
import com.user.iam.user.vo.ResetPasswordVO;
import com.user.iam.user.vo.UserVO;

public interface UserService {

    PageResult<UserVO> page(UserQueryDTO query);

    UserVO getById(Long id);

    UserVO create(UserCreateDTO dto);

    void update(Long id, UserUpdateDTO dto);

    /** 禁用/启用：禁用即踢下线 */
    void updateStatus(Long id, Integer status);

    /** 重置为随机密码并踢下线，新密码仅本次返回 */
    ResetPasswordVO resetPassword(Long id);

    void assignRoles(Long id, AssignRolesDTO dto);
}
