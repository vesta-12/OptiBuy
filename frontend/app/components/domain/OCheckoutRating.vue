<script setup lang="ts">
import { markRatingShown, ratingComment, shouldOfferRating } from '~/utils/analytics-rating'
import type { AppRating } from '~/utils/api-types-analytics'

/**
 * «Как вам оформление заказа?» (D-40) on the purchase page right after checkout: three answers and «Не сейчас».
 * «Плохо» opens an optional comment with a reminder not to write personal data. Calm and small: it never takes focus,
 * is counted as shown the moment it appears (never again for this purchase, at most once per 14 days per device)
 * and is not offered to a user who switched the anonymous statistics off. The answer goes to the team under
 * a pseudonym (docs/api/11-analytics.md).
 */
const props = defineProps<{ purchaseId: string }>()

type Phase = 'hidden' | 'ask' | 'comment' | 'thanks'

const api = useAnalyticsApi()
const phase = ref<Phase>('hidden')
const comment = ref('')
const sending = ref(false)
const failed = ref(false)
const thanksBad = ref(false)
const headingId = useId()
const commentRef = useTemplateRef<HTMLElement>('commentBox')

const storage = (): Storage | null => {
  try {
    return window.localStorage
  }
  catch {
    return null
  }
}

onMounted(() => {
  const store = storage()
  const now = new Date()
  if (!shouldOfferRating(store, props.purchaseId, now)) {
    return
  }
  markRatingShown(store, props.purchaseId, now)
  phase.value = 'ask'
})

const send = async (rating: AppRating): Promise<void> => {
  sending.value = true
  failed.value = false
  try {
    const text = rating === 'BAD' ? ratingComment(comment.value) : undefined
    await api.sendRating({ rating, context: 'CHECKOUT', ...(text ? { comment: text } : {}) })
    phase.value = 'thanks'
    thanksBad.value = rating === 'BAD'
  }
  catch {
    failed.value = true
  }
  finally {
    sending.value = false
  }
}
const choose = async (rating: AppRating): Promise<void> => {
  if (rating === 'BAD') {
    phase.value = 'comment'
    await nextTick()
    // Focus moves only after the person's own choice, to the field that just appeared.
    commentRef.value?.querySelector('textarea')?.focus()
    return
  }
  await send(rating)
}

const dismiss = (): void => {
  phase.value = 'hidden'
}

const OPTIONS: { rating: AppRating, key: 'bad' | 'ok' | 'good' }[] = [
  { rating: 'BAD', key: 'bad' },
  { rating: 'OK', key: 'ok' },
  { rating: 'GOOD', key: 'good' },
]
</script>

<template>
  <OCard
    v-if="phase !== 'hidden'"
    as="section"
    variant="mint"
    padding="sm"
    :aria-labelledby="headingId"
    data-test="checkout-rating"
  >
    <template v-if="phase === 'thanks'">
      <p
        :id="headingId"
        class="text-sm font-medium text-ink"
        role="status"
      >
        {{ thanksBad ? $t('purchasePages.rating.thanksBad') : $t('purchasePages.rating.thanks') }}
      </p>
    </template>

    <template v-else>
      <div>
        <h2
          :id="headingId"
          class="text-sm font-semibold text-ink"
        >
          {{ $t('purchasePages.rating.title') }}
        </h2>
        <p class="mt-0.5 text-xs text-muted">
          {{ $t('purchasePages.rating.hint') }}
        </p>
      </div>

      <div
        v-if="phase === 'ask'"
        class="flex flex-wrap items-center gap-2"
        role="group"
        :aria-label="$t('purchasePages.rating.group')"
      >
        <OButton
          v-for="option in OPTIONS"
          :key="option.rating"
          variant="secondary"
          size="sm"
          :disabled="sending"
          :data-rating="option.rating"
          @click="choose(option.rating)"
        >
          {{ $t(`purchasePages.rating.${option.key}`) }}
        </OButton>
        <OButton
          variant="ghost"
          size="sm"
          :disabled="sending"
          data-test="rating-later"
          @click="dismiss"
        >
          {{ $t('purchasePages.rating.later') }}
        </OButton>
      </div>

      <div
        v-else
        ref="commentBox"
        class="flex flex-col gap-3"
      >
        <OTextarea
          v-model="comment"
          :label="$t('purchasePages.rating.commentLabel')"
          :hint="$t('purchasePages.rating.commentHint')"
          :rows="3"
          :maxlength="1000"
          autocomplete="off"
        />
        <div class="flex flex-wrap items-center gap-2">
          <OButton
            size="sm"
            :disabled="sending"
            data-test="rating-send"
            @click="send('BAD')"
          >
            {{ $t('purchasePages.rating.send') }}
          </OButton>
          <OButton
            variant="ghost"
            size="sm"
            :disabled="sending"
            data-test="rating-later"
            @click="dismiss"
          >
            {{ $t('purchasePages.rating.later') }}
          </OButton>
        </div>
      </div>

      <p
        v-if="failed"
        class="text-xs text-error"
        role="alert"
      >
        {{ $t('purchasePages.rating.error') }}
      </p>
    </template>
  </OCard>
</template>
