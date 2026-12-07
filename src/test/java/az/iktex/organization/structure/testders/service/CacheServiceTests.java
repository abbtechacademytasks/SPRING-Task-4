package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Author;
import az.iktex.organization.structure.testders.entity.AuthorBook;
import az.iktex.organization.structure.testders.entity.Book;
import az.iktex.organization.structure.testders.entity.Course;
import az.iktex.organization.structure.testders.entity.Department;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.exception.InvalidRequestException;
import az.iktex.organization.structure.testders.response.CacheStatsResponse;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Cache;
import org.hibernate.SessionFactory;
import org.hibernate.stat.CacheRegionStatistics;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CacheServiceTests {
    private final EntityManagerFactory entityManagerFactory = mock(EntityManagerFactory.class);
    private final SessionFactory sessionFactory = mock(SessionFactory.class);
    private final Statistics statistics = mock(Statistics.class);
    private final CacheService service = new CacheService(entityManagerFactory);

    @Test
    void returnsGlobalCountersAndStatisticsForEveryRegion() {
        var emptyRegion = mock(CacheRegionStatistics.class);
        var region = mock(CacheRegionStatistics.class);
        when(entityManagerFactory.unwrap(SessionFactory.class)).thenReturn(sessionFactory);
        when(sessionFactory.getStatistics()).thenReturn(statistics);
        when(statistics.getDomainDataRegionStatistics(anyString())).thenReturn(emptyRegion);
        when(statistics.getDomainDataRegionStatistics("courses")).thenReturn(region);
        when(statistics.getSecondLevelCacheHitCount()).thenReturn(12L);
        when(statistics.getSecondLevelCacheMissCount()).thenReturn(2L);
        when(statistics.getSecondLevelCachePutCount()).thenReturn(3L);
        when(statistics.getQueryCacheHitCount()).thenReturn(4L);
        when(region.getHitCount()).thenReturn(5L);
        when(region.getMissCount()).thenReturn(6L);
        when(region.getPutCount()).thenReturn(7L);

        var response = service.getStats();

        assertThat(response.secondLevelCacheHitCount()).isEqualTo(12);
        assertThat(response.secondLevelCacheMissCount()).isEqualTo(2);
        assertThat(response.secondLevelCachePutCount()).isEqualTo(3);
        assertThat(response.queryCacheHitCount()).isEqualTo(4);
        assertThat(response.regions()).containsOnlyKeys("courses", "departments", "authors", "books",
                "author-books", "author-authorBooks", "book-authorBooks");
        assertThat(response.regions().get("courses")).isEqualTo(new CacheStatsResponse.RegionStats(5, 6, 7));
        assertThat(response.regions().get("books")).isEqualTo(new CacheStatsResponse.RegionStats(0, 0, 0));
        for (String regionName : response.regions().keySet()) {
            verify(statistics).getDomainDataRegionStatistics(regionName);
        }
    }

    @Test
    void evictsAllRegions() {
        Cache cache = mock(Cache.class);
        when(entityManagerFactory.unwrap(SessionFactory.class)).thenReturn(sessionFactory);
        when(sessionFactory.getCache()).thenReturn(cache);

        service.clearCache();

        verify(cache).evictAllRegions();
    }

    @Test
    void clearsStatistics() {
        when(entityManagerFactory.unwrap(SessionFactory.class)).thenReturn(sessionFactory);
        when(sessionFactory.getStatistics()).thenReturn(statistics);

        service.resetStats();

        verify(statistics).clear();
    }

    @ParameterizedTest
    @MethodSource("entityRegions")
    void evictsOnlyTheRequestedEntityType(String region, Class<?> entityType) {
        jakarta.persistence.Cache cache = mock(jakarta.persistence.Cache.class);
        when(entityManagerFactory.getCache()).thenReturn(cache);

        service.clearEntityCache(region);

        verify(cache).evict(entityType);
        verifyNoMoreInteractions(cache);
    }

    private static Stream<Arguments> entityRegions() {
        return Stream.of(
                Arguments.of("courses", Course.class),
                Arguments.of("departments", Department.class),
                Arguments.of("authors", Author.class),
                Arguments.of("books", Book.class),
                Arguments.of("author-books", AuthorBook.class)
        );
    }

    @Test
    void rejectsUnknownRegionsBeforeUsingTheCache() {
        assertThatThrownBy(() -> service.clearEntityCache("unknown"))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.UNKNOWN_CACHE_REGION));
        verifyNoInteractions(entityManagerFactory);
    }
}
