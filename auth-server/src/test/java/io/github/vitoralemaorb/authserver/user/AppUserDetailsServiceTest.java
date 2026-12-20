package io.github.vitoralemaorb.authserver.user;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class AppUserDetailsServiceTest {

    @Mock
    private AppUserRepository appUserRepository;

    @InjectMocks
    private AppUserDetailsService appUserDetailsService;

    @Test
    @DisplayName("Carrega o usuário ativo com o hash da senha")
    void loadsAnActiveUser() {
        given(appUserRepository.findByUsername("ana"))
                .willReturn(Optional.of(new AppUser("ana", "{bcrypt}hash", "52998224725")));

        UserDetails user = appUserDetailsService.loadUserByUsername("ana");

        assertThat(user.getUsername()).isEqualTo("ana");
        assertThat(user.getPassword()).isEqualTo("{bcrypt}hash");
        assertThat(user.isEnabled()).isTrue();
    }

    @Test
    @DisplayName("Marca como desativado o usuário bloqueado")
    void marksABlockedUserAsDisabled() {
        AppUser blockedUser = new AppUser("ana", "{bcrypt}hash", "52998224725");
        blockedUser.disable();
        given(appUserRepository.findByUsername("ana")).willReturn(Optional.of(blockedUser));

        UserDetails user = appUserDetailsService.loadUserByUsername("ana");

        assertThat(user.isEnabled()).isFalse();
    }

    @Test
    @DisplayName("Lança UsernameNotFoundException quando o usuário não existe")
    void throwsWhenTheUserDoesNotExist() {
        given(appUserRepository.findByUsername("bruno")).willReturn(Optional.empty());

        assertThatThrownBy(() -> appUserDetailsService.loadUserByUsername("bruno"))
                .isInstanceOf(UsernameNotFoundException.class);
    }
}
