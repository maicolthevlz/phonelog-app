import { useEffect, useMemo, useState } from 'react';
import { ActivityIndicator, SectionList, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import type { ChangeCategory, ChangeEvent } from '../../platform/types';
import { useTimeline } from '../../state/useEngines';
import { ChipRow, EmptyState, PrimaryButton, QuietButton, ScreenHeader, SearchField, Txt } from '../components';
import { useAppLabels } from '../model';
import { TimelineRow } from '../Timeline';
import { space, useTheme } from '../theme';

/**
 * Historial: la línea temporal completa, por bandejas de tiempo y filtrable.
 *
 * Los datos los calcula `TimelineEngine` **en el dispositivo** (núcleo Java), no esta
 * pantalla. Antes se agrupaba aquí en TypeScript, lo que duplicaba reglas del núcleo y
 * además daba menos: el motor recalcula las bandejas contra una referencia, busca sin
 * acentos, deduplica por identidad semántica y pagina de forma estable. Nada de eso
 * existía en el cliente.
 */

const FILTERS: readonly ChangeCategory[] = ['Todo', 'Apps', 'Espacio', 'Uso', 'Observación'];

const PAGE = 50;

/** Espera a que se deje de teclear: buscar recorre todos los cambios guardados. */
const SEARCH_DELAY_MS = 250;

export function HistoryScreen({
  onBack,
  onSelectEvent,
  onTimeMachine,
}: {
  onBack: () => void;
  onSelectEvent: (event: ChangeEvent) => void;
  onTimeMachine?: () => void;
}) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const labels = useAppLabels();
  const [category, setCategory] = useState<ChangeCategory>('Todo');
  const [typed, setTyped] = useState('');
  const [search, setSearch] = useState('');

  useEffect(() => {
    const timer = setTimeout(() => setSearch(typed.trim()), SEARCH_DELAY_MS);
    return () => clearTimeout(timer);
  }, [typed]);

  const { data, loading, error, refresh, loadMore } = useTimeline(category, search, PAGE);
  const sections = useMemo(
    () => (data?.sections ?? []).map(section => ({ title: section.label, key: section.bucket, data: section.events })),
    [data],
  );

  const empty =
    error !== null ? (
      <View style={styles.centered}>
        <Txt token="body" tone="text2" style={styles.centeredText}>
          {error}
        </Txt>
        <PrimaryButton label="Reintentar" onPress={refresh} />
      </View>
    ) : data === null ? (
      <View style={styles.centered}>
        <ActivityIndicator color={theme.coral} />
      </View>
    ) : (
      <EmptyState
        message={
          search.length > 0
            ? `Ningún cambio coincide con «${search}».`
            : 'No hay cambios observados con este filtro.'
        }
      />
    );

  return (
    <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
      <View style={styles.head}>
        <ScreenHeader
          title="Historial"
          subtitle={
            data !== null && data.total > 0
              ? `${data.total} ${data.total === 1 ? 'cambio observado' : 'cambios observados'}`
              : undefined
          }
          onBack={onBack}
        />
        <SearchField value={typed} onChange={setTyped} placeholder="Buscar en el historial" />
        {onTimeMachine ? <QuietButton label="Time Machine · Replay" icon="clock" onPress={onTimeMachine} /> : null}
        <ChipRow options={FILTERS} value={category} onChange={setCategory} />
      </View>

      <SectionList
        sections={sections}
        keyExtractor={event => event.id}
        renderSectionHeader={({ section }) => (
          <Txt token="subStrong" tone="text2" style={styles.groupTitle} heading>
            {section.title}
          </Txt>
        )}
        renderItem={({ item, index, section }) => (
          <TimelineRow
            event={item}
            index={index}
            isLast={index === section.data.length - 1}
            label={item.packageName ? labels.get(item.packageName) : undefined}
            onPress={() => onSelectEvent(item)}
          />
        )}
        ListEmptyComponent={empty}
        ListFooterComponent={
          data === null || data.sections.length === 0 ? undefined : data.hasMore ? (
            <View style={styles.more}>
              {loading ? (
                <ActivityIndicator color={theme.coral} />
              ) : (
                <QuietButton label={`Ver más (${data.total - data.returned} restantes)`} onPress={loadMore} />
              )}
            </View>
          ) : data.deduplicated > 0 ? (
            // Lo que el motor descartó se declara: un repetido oculto sin avisar es una
            // cifra que no cuadra con la lista.
            <Txt token="note" tone="text3" style={styles.footnote}>
              {data.deduplicated === 1
                ? 'Se ocultó 1 registro repetido.'
                : `Se ocultaron ${data.deduplicated} registros repetidos.`}
            </Txt>
          ) : undefined
        }
        onEndReached={loadMore}
        onEndReachedThreshold={0.6}
        stickySectionHeadersEnabled={false}
        showsVerticalScrollIndicator={false}
        keyboardShouldPersistTaps="handled"
        contentContainerStyle={styles.body}
      />
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
  },
  head: {
    paddingHorizontal: space.screen,
    gap: space.lg,
    paddingBottom: space.md,
  },
  body: {
    paddingHorizontal: space.screen,
    paddingBottom: space.xxxl,
  },
  groupTitle: {
    marginTop: space.xl,
    marginBottom: space.sm,
  },
  centered: {
    paddingTop: space.xxxl,
    alignItems: 'center',
    gap: space.xxl,
  },
  centeredText: {
    textAlign: 'center',
  },
  more: {
    marginTop: space.xxl,
  },
  footnote: {
    marginTop: space.lg,
    textAlign: 'center',
  },
});
