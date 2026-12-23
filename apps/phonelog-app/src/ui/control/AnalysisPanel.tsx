import { useEffect, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import { expansionSource as source, type AnalysisRow, type HistoryReport } from '../../platform/expansionSource';
import { ChipRow, PrimaryButton, QuietButton, Txt } from '../components';
import { space } from '../theme';
import { AnalysisRows } from './AnalysisRows';
import { ExperimentsPanel } from './ExperimentsPanel';
import { Field, type Task } from './task';

const TOOLS = ['Informes', 'Preguntar', 'Experimentos'] as const;

const REPORTS = {
  Espacio: 'storage',
  Hábitos: 'habits',
  Actualizaciones: 'updates',
  'Lo más llamativo': 'radar',
} as const;
type ReportName = keyof typeof REPORTS;

const EXAMPLES = [
  '¿Qué apps crecieron este mes?',
  '¿Qué apps usé más la semana pasada?',
  '¿Qué se actualizó ayer?',
  'Compara esta semana con la anterior',
];

export function AnalysisPanel({ task, report }: { task: Task; report: HistoryReport | null }) {
  const [tool, setTool] = useState<(typeof TOOLS)[number]>('Informes');
  const [name, setName] = useState<ReportName>('Espacio');
  const [question, setQuestion] = useState('');
  const [answer, setAnswer] = useState<{ question: string; rows: AnalysisRow[] } | null>(null);

  useEffect(() => setAnswer(null), [tool]);

  const ask = (text: string) => {
    setQuestion(text);
    void task.run(async () => setAnswer({ question: text, rows: await source.ask(text) }));
  };
  const typed = question.trim();

  return (
    <View style={styles.panel}>
      <ChipRow options={TOOLS} value={tool} onChange={setTool} />

      {tool === 'Informes' && report ? (
        <>
          <ChipRow options={Object.keys(REPORTS) as ReportName[]} value={name} onChange={setName} />
          <AnalysisRows rows={report[REPORTS[name]]} />
        </>
      ) : null}

      {tool === 'Preguntar' ? (
        <>
          <Txt token="h2" heading>
            Ask PHONELOG
          </Txt>
          <Txt token="body" tone="text2">
            Responde con tu historial, sin conexión. Entiende apps, fechas y comparaciones; si no entiende
            algo, lo dice.
          </Txt>
          <Field
            label="Pregunta a PHONELOG"
            value={question}
            onChangeText={setQuestion}
            maxLength={500}
            placeholder="¿Qué quieres saber?"
            returnKeyType="search"
            onSubmitEditing={() => (typed ? ask(typed) : undefined)}
          />
          <PrimaryButton label="Preguntar" onPress={task.busy || !typed ? undefined : () => ask(typed)} />
          {answer ? (
            <>
              <Txt token="rowTitle" heading>
                {answer.question}
              </Txt>
              <AnalysisRows rows={answer.rows} />
            </>
          ) : (
            EXAMPLES.map(example => (
              <QuietButton key={example} label={example} onPress={task.busy ? undefined : () => ask(example)} />
            ))
          )}
        </>
      ) : null}

      {tool === 'Experimentos' ? <ExperimentsPanel task={task} /> : null}
    </View>
  );
}

const styles = StyleSheet.create({
  panel: {
    gap: space.lg,
  },
});
