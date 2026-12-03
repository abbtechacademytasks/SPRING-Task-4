package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Passport;
import az.iktex.organization.structure.testders.entity.User;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.enums.Gender;
import az.iktex.organization.structure.testders.exception.AlreadyExistsException;
import az.iktex.organization.structure.testders.exception.NotFoundException;
import az.iktex.organization.structure.testders.mapper.PassportMapper;
import az.iktex.organization.structure.testders.mapper.UserMapper;
import az.iktex.organization.structure.testders.repository.PassportRepository;
import az.iktex.organization.structure.testders.repository.UserRepository;
import az.iktex.organization.structure.testders.request.PassportRequest;
import az.iktex.organization.structure.testders.request.UserRequest;
import az.iktex.organization.structure.testders.response.PassportResponse;
import az.iktex.organization.structure.testders.response.UserResponse;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UserServiceTests {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final PassportRepository passportRepository = mock(PassportRepository.class);
    private final UserMapper userMapper = mock(UserMapper.class);
    private final PassportMapper passportMapper = mock(PassportMapper.class);
    private final UserService service = new UserService(userRepository, passportRepository, userMapper, passportMapper);

    private final UserRequest request = new UserRequest("Leyla", "Aliyeva", "leyla@example.test", Gender.FEMALE);
    private final UserResponse response = new UserResponse(
            7L, request.name(), request.surname(), request.email(), request.gender(), null);
    private final PassportRequest passportRequest = new PassportRequest("AZ-123", LocalDate.of(2020, 1, 15), "Azerbaijan");
    private final PassportResponse passportResponse = new PassportResponse(
            2L, passportRequest.serialNumber(), passportRequest.issueDate(), passportRequest.country());
    private final User user = new User();
    private final Passport passport = new Passport();

    @Test
    void createsUserAndMapsSavedEntity() {
        User saved = new User();
        when(userMapper.toEntity(request)).thenReturn(user);
        when(userRepository.save(user)).thenReturn(saved);
        when(userMapper.toResponse(saved)).thenReturn(response);

        assertThat(service.create(request)).isEqualTo(response);
    }

    @Test
    void rejectsDuplicateEmailOnCreate() {
        when(userRepository.existsByEmail(request.email())).thenReturn(true);

        var error = assertThrows(AlreadyExistsException.class, () -> service.create(request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.USER_EMAIL_EXISTS);
        verifyNoInteractions(userMapper);
        verify(userRepository, never()).save(any());
    }

    @Test
    void retrievesUserWithPassportById() {
        givenUser();
        when(userMapper.toResponse(user)).thenReturn(response);

        assertThat(service.getById(7L)).isEqualTo(response);
    }

    @Test
    void rejectsUnknownUserOnRead() {
        var error = assertThrows(NotFoundException.class, () -> service.getById(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_FOUND);
        assertThat(error.getArgs()).containsExactly("7");
        verifyNoInteractions(userMapper);
    }

    @Test
    void updatesExistingUser() {
        givenUser();
        when(userMapper.toResponse(user)).thenReturn(response);

        assertThat(service.update(7L, request)).isEqualTo(response);
        verify(userRepository).existsByEmailAndIdNot(request.email(), 7L);
        verify(userMapper).updateEntity(request, user);
    }

    @Test
    void rejectsUnknownUserOnUpdate() {
        var error = assertThrows(NotFoundException.class, () -> service.update(7L, request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_FOUND);
        verifyNoInteractions(userMapper);
    }

    @Test
    void rejectsEmailUsedByAnotherUserOnUpdate() {
        givenUser();
        when(userRepository.existsByEmailAndIdNot(request.email(), 7L)).thenReturn(true);

        var error = assertThrows(AlreadyExistsException.class, () -> service.update(7L, request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.USER_EMAIL_USED);
        verifyNoInteractions(userMapper);
    }

    @Test
    void deletesExistingUser() {
        givenUser();

        service.delete(7L);

        verify(userRepository).delete(user);
    }

    @Test
    void rejectsUnknownUserOnDelete() {
        var error = assertThrows(NotFoundException.class, () -> service.delete(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_FOUND);
        verify(userRepository, never()).delete(any());
    }

    @Test
    void retrievesUserByEmail() {
        when(userRepository.findByEmail(request.email())).thenReturn(Optional.of(user));
        when(userMapper.toResponse(user)).thenReturn(response);

        assertThat(service.getByEmail(request.email())).isEqualTo(response);
    }

    @Test
    void rejectsUnknownEmail() {
        var error = assertThrows(NotFoundException.class, () -> service.getByEmail(request.email()));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_FOUND);
        assertThat(error.getArgs()).containsExactly(request.email());
    }

    @Test
    void listsAllUsersWithoutGenderFilter() {
        var users = List.of(user);
        when(userRepository.findAll()).thenReturn(users);
        when(userMapper.toResponseList(users)).thenReturn(List.of(response));

        assertThat(service.getAll(null)).containsExactly(response);
    }

    @Test
    void listsUsersMatchingGender() {
        var users = List.of(user);
        when(userRepository.findAllByGender(Gender.FEMALE)).thenReturn(users);
        when(userMapper.toResponseList(users)).thenReturn(List.of(response));

        assertThat(service.getAll(Gender.FEMALE)).containsExactly(response);
    }

    @Test
    void listsUsersWithoutPassport() {
        var users = List.of(user);
        when(userRepository.findAllWithoutPassport()).thenReturn(users);
        when(userMapper.toResponseList(users)).thenReturn(List.of(response));

        assertThat(service.getAllWithoutPassport()).containsExactly(response);
    }

    @Test
    void linksPassportToUserBeforeSavingIt() {
        givenUser();
        Passport saved = new Passport();
        when(passportMapper.toEntity(passportRequest)).thenReturn(passport);
        when(passportRepository.save(passport)).thenAnswer(invocation -> {
            assertThat(user.getPassport()).isSameAs(passport);
            assertThat(passport.getUser()).isSameAs(user);
            return saved;
        });
        when(passportMapper.toResponse(saved)).thenReturn(passportResponse);

        assertThat(service.addPassport(7L, passportRequest)).isEqualTo(passportResponse);
    }

    @Test
    void rejectsAddingPassportForUnknownUser() {
        var error = assertThrows(NotFoundException.class, () -> service.addPassport(7L, passportRequest));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_FOUND);
        verifyNoInteractions(passportRepository, passportMapper);
    }

    @Test
    void rejectsAddingSecondPassportForUser() {
        givenUser();
        user.setPassport(passport);

        var error = assertThrows(AlreadyExistsException.class, () -> service.addPassport(7L, passportRequest));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.USER_PASSPORT_EXISTS);
        assertThat(user.getPassport()).isSameAs(passport);
        verifyNoInteractions(passportRepository, passportMapper);
    }

    @Test
    void rejectsPassportWithDuplicateSerialNumber() {
        givenUser();
        when(passportRepository.existsBySerialNumber(passportRequest.serialNumber())).thenReturn(true);

        var error = assertThrows(AlreadyExistsException.class, () -> service.addPassport(7L, passportRequest));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.PASSPORT_SERIAL_EXISTS);
        assertThat(user.getPassport()).isNull();
        verify(passportRepository, never()).save(any());
        verifyNoInteractions(passportMapper);
    }

    @Test
    void retrievesUsersPassport() {
        givenUser();
        user.setPassport(passport);
        when(passportMapper.toResponse(passport)).thenReturn(passportResponse);

        assertThat(service.getPassport(7L)).isEqualTo(passportResponse);
    }

    @Test
    void rejectsPassportLookupForUnknownUser() {
        var error = assertThrows(NotFoundException.class, () -> service.getPassport(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_FOUND);
        verifyNoInteractions(passportMapper);
    }

    @Test
    void reportsMissingPassportForExistingUser() {
        givenUser();

        var error = assertThrows(NotFoundException.class, () -> service.getPassport(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.PASSPORT_NOT_FOUND);
        verifyNoInteractions(passportMapper);
    }

    @Test
    void detachesPassportFromUser() {
        givenUser();
        user.setPassport(passport);

        service.deletePassport(7L);

        assertThat(user.getPassport()).isNull();
        assertThat(passport.getUser()).isNull();
    }

    @Test
    void rejectsDeletingPassportForUnknownUser() {
        var error = assertThrows(NotFoundException.class, () -> service.deletePassport(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.USER_NOT_FOUND);
    }

    @Test
    void reportsMissingPassportOnDelete() {
        givenUser();

        var error = assertThrows(NotFoundException.class, () -> service.deletePassport(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.PASSPORT_NOT_FOUND);
    }

    private void givenUser() {
        when(userRepository.findByIdWithPassport(7L)).thenReturn(Optional.of(user));
    }
}
