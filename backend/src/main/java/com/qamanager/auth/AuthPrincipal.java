package com.qamanager.auth;

import com.qamanager.member.AccountRole;
import com.qamanager.member.TeamMember;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

public record AuthPrincipal(
    Long id,
    String username,
    String passwordHash,
    String displayName,
    AccountRole accountRole,
    /** 임시 비밀번호 상태 — true 면 비밀번호 변경 외 API 는 PasswordResetGuardInterceptor 가 막는다. */
    boolean passwordResetRequired
) implements UserDetails {

    public static AuthPrincipal from(TeamMember m) {
        return new AuthPrincipal(m.getId(), m.getUsername(), m.getPasswordHash(), m.getName(), m.getAccountRole(),
            m.isPasswordResetRequired());
    }

    public boolean isAdmin() {
        return accountRole == AccountRole.ADMIN;
    }

    @Override public Collection<? extends GrantedAuthority> getAuthorities() {
        return isAdmin()
            ? List.of(new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("ROLE_USER"))
            : List.of(new SimpleGrantedAuthority("ROLE_USER"));
    }
    @Override public String getPassword() { return passwordHash; }
    @Override public String getUsername() { return username; }
    @Override public boolean isAccountNonExpired() { return true; }
    @Override public boolean isAccountNonLocked() { return true; }
    @Override public boolean isCredentialsNonExpired() { return true; }
    @Override public boolean isEnabled() { return true; }
}
