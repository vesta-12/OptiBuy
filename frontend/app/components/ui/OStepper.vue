<script setup lang="ts">
/**
 * Progress through a multi-step flow (new purchase, supplier onboarding). Not a navigation control:
 * it shows where the user is, the page moves between steps. From `md` it is a numbered horizontal
 * list; below `md` it collapses to one line «Шаг 2 из 4 · Название» plus a thin progress bar.
 * The current step carries `aria-current="step"`; finished steps get a check mark AND a
 * screen-reader word, so state never rests on colour alone.
 * Without `completed`, every step before `current` counts as finished.
 */
type Step = {
  id: string
  label: string
  description?: string
}

const props = defineProps<{
  steps: Step[]
  /** `id` of the current step. */
  current: string
  completed?: string[]
}>()

const currentIndex = computed(() => props.steps.findIndex(step => step.id === props.current))
const currentStep = computed(() => props.steps[currentIndex.value])

type StepState = 'completed' | 'current' | 'upcoming'

const stateOf = (step: Step, index: number): StepState => {
  if (step.id === props.current) {
    return 'current'
  }
  const done = props.completed ? props.completed.includes(step.id) : index < currentIndex.value
  return done ? 'completed' : 'upcoming'
}

const circleClasses: Record<StepState, string> = {
  completed: 'border-transparent bg-mint text-action',
  current: 'border-transparent bg-action text-on-action',
  upcoming: 'border-line text-muted',
}

const percent = computed(() => (currentIndex.value < 0 || props.steps.length === 0
  ? 0
  : Math.round(((currentIndex.value + 1) / props.steps.length) * 100)))
</script>

<template>
  <div>
    <ol
      class="hidden items-start md:flex"
      :aria-label="$t('ui.stepper.label')"
    >
      <li
        v-for="(step, index) in props.steps"
        :key="step.id"
        class="flex min-w-0 flex-1 items-start gap-3 last:flex-none"
        :aria-current="stateOf(step, index) === 'current' ? 'step' : undefined"
      >
        <span
          :class="['grid size-9 shrink-0 place-items-center rounded-full border text-sm font-semibold tabular-nums transition-colors duration-short', circleClasses[stateOf(step, index)]]"
          aria-hidden="true"
        >
          <OIcon
            v-if="stateOf(step, index) === 'completed'"
            name="check"
            :size="16"
          />
          <template v-else>{{ index + 1 }}</template>
        </span>
        <span class="min-w-0 pt-1.5">
          <span :class="['block text-sm leading-snug', stateOf(step, index) === 'upcoming' ? 'font-medium text-muted' : 'font-semibold text-ink']">
            {{ step.label }}
            <span
              v-if="stateOf(step, index) === 'completed'"
              class="sr-only"
            >, {{ $t('ui.stepper.completed') }}</span>
          </span>
          <span
            v-if="step.description"
            class="mt-0.5 block text-xs leading-snug text-muted"
          >{{ step.description }}</span>
        </span>
        <span
          v-if="index < props.steps.length - 1"
          :class="['mt-[1.125rem] mr-3 h-px min-w-6 flex-1 transition-colors duration-short', stateOf(step, index) === 'completed' ? 'bg-action' : 'bg-line']"
          aria-hidden="true"
        />
      </li>
    </ol>

    <div
      v-if="currentStep"
      class="flex flex-col gap-2 md:hidden"
    >
      <p class="text-sm font-semibold text-ink">
        {{ $t('ui.stepper.stepOf', { n: currentIndex + 1, total: props.steps.length }) }}
        <span class="font-normal text-muted"> · {{ currentStep.label }}</span>
      </p>
      <!-- The text above already states the position; the bar is a visual echo. -->
      <div aria-hidden="true">
        <OProgress
          :value="percent"
          :label="$t('ui.stepper.stepOf', { n: currentIndex + 1, total: props.steps.length })"
          hide-label
          :show-value="false"
        />
      </div>
    </div>
  </div>
</template>
