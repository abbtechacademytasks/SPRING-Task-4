package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Author;
import az.iktex.organization.structure.testders.entity.AuthorBook;
import az.iktex.organization.structure.testders.entity.Book;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.exception.BaseException;
import az.iktex.organization.structure.testders.mapper.BookMapperImpl;
import az.iktex.organization.structure.testders.repository.AuthorBookRepository;
import az.iktex.organization.structure.testders.repository.AuthorRepository;
import az.iktex.organization.structure.testders.repository.BookRepository;
import az.iktex.organization.structure.testders.request.BookRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class BookServiceTests {
    private final BookRepository books = mock(BookRepository.class);
    private final AuthorRepository authors = mock(AuthorRepository.class);
    private final AuthorBookRepository links = mock(AuthorBookRepository.class);
    private final BookService service = new BookService(books, authors, links, new BookMapperImpl());
    private final Book book = new Book();
    private final Author author = new Author();
    private final BookRequest request = new BookRequest("Frankenstein", new BigDecimal("12.50"), 280);

    @Test
    void createsABookAndReturnsItsStoredDetails() {
        when(books.save(any(Book.class))).thenAnswer(invocation -> {
            Book stored = invocation.getArgument(0);
            stored.setId(8L);
            return stored;
        });

        var response = service.create(request);

        assertThat(response.id()).isEqualTo(8L);
        assertThat(response.title()).isEqualTo("Frankenstein");
        assertThat(response.price()).isEqualByComparingTo("12.50");
        assertThat(response.pageCount()).isEqualTo(280);
    }

    @Test
    void rejectsDuplicateTitleOnCreate() {
        when(books.existsByTitle("Frankenstein")).thenReturn(true);

        assertError(ErrorCode.BOOK_ALREADY_EXISTS, () -> service.create(request));
        verify(books, never()).save(any(Book.class));
    }

    @Test
    void readsDetailsWithAuthors() {
        author.setName("Mary");
        author.addBook(book);
        book.setTitle("Frankenstein");
        when(books.findByIdWithAuthors(8L)).thenReturn(Optional.of(book));

        var response = service.getById(8L);

        assertThat(response.title()).isEqualTo("Frankenstein");
        assertThat(response.authors()).singleElement()
                .satisfies(authorResponse -> assertThat(authorResponse.name()).isEqualTo("Mary"));
    }

    @Test
    void listsBooksWithTitleAndPriceFilters() {
        book.setTitle("Frankenstein");
        Book inexpensiveBook = new Book();
        inexpensiveBook.setTitle("The Time Machine");
        when(books.findAll()).thenReturn(List.of(book, inexpensiveBook));
        when(books.findAllByTitleContainingIgnoreCase("frank")).thenReturn(List.of(book));
        when(books.findAllByPriceLessThanEqualOrderByPriceAsc(BigDecimal.TEN)).thenReturn(List.of(inexpensiveBook));

        assertThat(service.getAll(null)).extracting(item -> item.title())
                .containsExactly("Frankenstein", "The Time Machine");
        assertThat(service.getAll("frank")).extracting(item -> item.title()).containsExactly("Frankenstein");
        assertThat(service.getCheaperThan(BigDecimal.TEN)).extracting(item -> item.title())
                .containsExactly("The Time Machine");
    }

    @Test
    void rejectsOperationsOnAnUnknownBook() {
        assertError(ErrorCode.BOOK_NOT_FOUND, () -> service.getById(8L));
        assertError(ErrorCode.BOOK_NOT_FOUND, () -> service.update(8L, request));
        assertError(ErrorCode.BOOK_NOT_FOUND, () -> service.delete(8L));

        when(authors.findById(7L)).thenReturn(Optional.of(author));
        assertError(ErrorCode.BOOK_NOT_FOUND, () -> service.addAuthor(8L, 7L));
        verifyNoInteractions(links);
    }

    @Test
    void updatesTitleAndPriceOnAnExistingBook() {
        when(books.findById(8L)).thenReturn(Optional.of(book));

        assertThat(service.update(8L, request).title()).isEqualTo("Frankenstein");
        assertThat(book.getPrice()).isEqualByComparingTo("12.50");
    }

    @Test
    void refusesToRenameABookToADuplicateTitle() {
        when(books.findById(8L)).thenReturn(Optional.of(book));
        when(books.existsByTitleAndIdNot("Frankenstein", 8L)).thenReturn(true);

        assertError(ErrorCode.BOOK_ALREADY_EXISTS, () -> service.update(8L, request));
        assertThat(book.getTitle()).isNull();
    }

    @Test
    void deletesAnExistingBook() {
        when(books.findById(8L)).thenReturn(Optional.of(book));

        service.delete(8L);

        verify(books).delete(book);
    }

    @Test
    void createsTheSameAuthorBookLinkInBothCollections() {
        when(authors.findById(7L)).thenReturn(Optional.of(author));
        when(books.findById(8L)).thenReturn(Optional.of(book));

        service.addAuthor(8L, 7L);

        var link = ArgumentCaptor.forClass(AuthorBook.class);
        verify(links).save(link.capture());
        assertThat(link.getValue().getAuthor()).isSameAs(author);
        assertThat(link.getValue().getBook()).isSameAs(book);
        assertThat(author.getAuthorBooks()).containsExactly(link.getValue());
        assertThat(book.getAuthorBooks()).containsExactly(link.getValue());
    }

    @Test
    void refusesToLinkAnUnknownAuthor() {
        assertError(ErrorCode.AUTHOR_NOT_FOUND, () -> service.addAuthor(8L, 7L));
        verifyNoInteractions(links);
    }

    @Test
    void refusesToInsertAnExistingLink() {
        when(authors.findById(7L)).thenReturn(Optional.of(author));
        when(books.findById(8L)).thenReturn(Optional.of(book));
        when(links.existsByAuthorIdAndBookId(7L, 8L)).thenReturn(true);

        assertError(ErrorCode.BOOK_AUTHOR_ALREADY_LINKED, () -> service.addAuthor(8L, 7L));
        verify(links, never()).save(any());
    }

    @Test
    void removesTheLinkFromBothCollections() {
        author.addBook(book);
        AuthorBook link = author.getAuthorBooks().getFirst();
        when(links.findByAuthorIdAndBookId(7L, 8L)).thenReturn(Optional.of(link));

        service.removeAuthor(8L, 7L);

        assertThat(author.getAuthorBooks()).isEmpty();
        assertThat(book.getAuthorBooks()).isEmpty();
    }

    @Test
    void reportsANonexistentLinkOnRemoval() {
        assertError(ErrorCode.BOOK_AUTHOR_NOT_LINKED, () -> service.removeAuthor(8L, 7L));
    }

    private static void assertError(ErrorCode expected, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(BaseException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(expected));
    }
}
