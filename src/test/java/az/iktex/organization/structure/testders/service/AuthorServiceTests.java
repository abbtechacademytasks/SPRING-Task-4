package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Author;
import az.iktex.organization.structure.testders.entity.Book;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.exception.BaseException;
import az.iktex.organization.structure.testders.mapper.AuthorMapperImpl;
import az.iktex.organization.structure.testders.mapper.BookMapperImpl;
import az.iktex.organization.structure.testders.repository.AuthorRepository;
import az.iktex.organization.structure.testders.repository.BookRepository;
import az.iktex.organization.structure.testders.request.AuthorRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthorServiceTests {
    private final AuthorRepository authors = mock(AuthorRepository.class);
    private final BookRepository books = mock(BookRepository.class);
    private final AuthorService service = new AuthorService(authors, books, new AuthorMapperImpl(), new BookMapperImpl());
    private final Author author = new Author();
    private final AuthorRequest request = new AuthorRequest("Mary", "Shelley", "UK");

    @Test
    void createsAnAuthorAndReturnsTheStoredId() {
        when(authors.save(any(Author.class))).thenAnswer(invocation -> {
            Author stored = invocation.getArgument(0);
            stored.setId(7L);
            return stored;
        });

        var response = service.create(request);

        assertThat(response.id()).isEqualTo(7L);
        assertThat(response.name()).isEqualTo("Mary");
        assertThat(response.surname()).isEqualTo("Shelley");
        assertThat(response.country()).isEqualTo("UK");
    }

    @Test
    void rejectsDuplicateNameOnCreate() {
        when(authors.existsByNameAndSurname("Mary", "Shelley")).thenReturn(true);

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOfSatisfying(BaseException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AUTHOR_ALREADY_EXISTS));
        verify(authors, never()).save(any());
    }

    @Test
    void readsTheAuthorAndSupportsEachListFilter() {
        author.setId(7L);
        author.setCountry("UK");
        Author authorWithoutBooks = new Author();
        authorWithoutBooks.setId(9L);
        authorWithoutBooks.setCountry("AZ");
        when(authors.findById(7L)).thenReturn(Optional.of(author));
        when(authors.findAll()).thenReturn(List.of(author, authorWithoutBooks));
        when(authors.findAllByCountry("UK")).thenReturn(List.of(author));
        when(authors.findAllWithoutBooks()).thenReturn(List.of(authorWithoutBooks));

        var response = service.getById(7L);

        assertThat(response.country()).isEqualTo("UK");
        assertThat(service.getAll(null)).extracting(item -> item.id()).containsExactly(7L, 9L);
        assertThat(service.getAll("UK")).containsExactly(response);
        assertThat(service.getAllWithoutBooks()).extracting(item -> item.id()).containsExactly(9L);
    }

    @Test
    void listsBooksForAnExistingAuthor() {
        Book book = new Book();
        book.setTitle("Frankenstein");
        when(authors.existsById(7L)).thenReturn(true);
        when(books.findAllByAuthorId(7L)).thenReturn(List.of(book));

        assertThat(service.getBooks(7L)).singleElement()
                .satisfies(response -> assertThat(response.title()).isEqualTo("Frankenstein"));
    }

    @Test
    void rejectsReadsAndWritesForAnUnknownAuthor() {
        assertThatThrownBy(() -> service.getById(7L)).isInstanceOfSatisfying(BaseException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AUTHOR_NOT_FOUND));
        assertThatThrownBy(() -> service.getBooks(7L)).isInstanceOfSatisfying(BaseException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AUTHOR_NOT_FOUND));
        assertThatThrownBy(() -> service.update(7L, request)).isInstanceOfSatisfying(BaseException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AUTHOR_NOT_FOUND));
        assertThatThrownBy(() -> service.delete(7L)).isInstanceOfSatisfying(BaseException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AUTHOR_NOT_FOUND));
        verifyNoInteractions(books);
        verify(authors, never()).delete(any(Author.class));
    }

    @Test
    void updatesAnExistingAuthor() {
        when(authors.findById(7L)).thenReturn(Optional.of(author));

        assertThat(service.update(7L, request).name()).isEqualTo("Mary");
        assertThat(author.getSurname()).isEqualTo("Shelley");
    }

    @Test
    void refusesToRenameAnAuthorToAnExistingName() {
        when(authors.findById(7L)).thenReturn(Optional.of(author));
        when(authors.existsByNameAndSurnameAndIdNot("Mary", "Shelley", 7L)).thenReturn(true);

        assertThatThrownBy(() -> service.update(7L, request))
                .isInstanceOfSatisfying(BaseException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.AUTHOR_ALREADY_EXISTS));
        assertThat(author.getName()).isNull();
    }

    @Test
    void deletesAnExistingAuthor() {
        when(authors.findById(7L)).thenReturn(Optional.of(author));

        service.delete(7L);

        verify(authors).delete(author);
    }
}
