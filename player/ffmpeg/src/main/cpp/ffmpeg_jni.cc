/*
 * Copyright (C) 2016 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
#include <android/log.h>
#include <jni.h>
#include <stdlib.h>

extern "C" {
#ifdef __cplusplus
#define __STDC_CONSTANT_MACROS
#ifdef _STDINT_H
#undef _STDINT_H
#endif
#include <stdint.h>
#endif
#include <libavcodec/avcodec.h>
#include <libavutil/channel_layout.h>
#include <libavutil/error.h>
#include <libavutil/opt.h>
#include <libswresample/swresample.h>
}

#define LOG_TAG "ffmpeg_jni"
#define LOGE(...) \
  ((void)__android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__))
#define LOGD(...) \
  ((void)__android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__))

#define ERROR_STRING_BUFFER_LENGTH 256

// Output format corresponding to AudioFormat.ENCODING_PCM_16BIT.
static const AVSampleFormat OUTPUT_FORMAT_PCM_16BIT = AV_SAMPLE_FMT_S16;
// Output format corresponding to AudioFormat.ENCODING_PCM_FLOAT.
static const AVSampleFormat OUTPUT_FORMAT_PCM_FLOAT = AV_SAMPLE_FMT_FLT;

// LINT.IfChange
static const int AUDIO_DECODER_ERROR_INVALID_DATA = -1;
static const int AUDIO_DECODER_ERROR_OTHER = -2;
// LINT.ThenChange(../java/androidx/media3/decoder/ffmpeg/FfmpegAudioDecoder.java)

static jmethodID growOutputBufferMethod;

/**
 * Koi: converts decoded frames to the output format, stored in AVCodecContext.opaque.
 *
 * The channel layout, sample format and sample rate can change in the middle of a stream (for example
 * AC-3 switching from 5.1 to stereo), so the input side is rebuilt whenever a frame differs from the
 * previous one. The output side keeps the layout and rate of the first frame, because
 * FfmpegAudioDecoder reads them only once.
 */
struct Resampler {
  SwrContext* swr;
  AVChannelLayout inLayout;
  int inFormat;
  int inRate;
  AVChannelLayout outLayout;
  int outRate;
};

/**
 * Returns the AVCodec with the specified name, or NULL if it is not available.
 */
const AVCodec* getCodecByName(JNIEnv* env, jstring codecName);

/**
 * Allocates and opens a new AVCodecContext for the specified codec, passing the
 * provided extraData as initialization data for the decoder if it is non-NULL.
 * Returns the created context.
 */
AVCodecContext* createContext(JNIEnv* env, const AVCodec* codec,
                              jbyteArray extraData, jboolean outputFloat,
                              jint rawSampleRate, jint rawChannelCount);

struct GrowOutputBufferCallback {
  uint8_t* operator()(int requiredSize) const;

  JNIEnv* env;
  jobject thiz;
  jobject decoderOutputBuffer;
};

/**
 * Decodes the packet into the output buffer, returning the number of bytes
 * written, or a negative AUDIO_DECODER_ERROR constant value in the case of an
 * error.
 */
int decodePacket(AVCodecContext* context, AVPacket* packet,
                 uint8_t* outputBuffer, int outputSize,
                 GrowOutputBufferCallback growBuffer);

/**
 * Transforms ffmpeg AVERROR into a negative AUDIO_DECODER_ERROR constant value.
 */
int transformError(int errorNumber);

/**
 * Outputs a log message describing the avcodec error number.
 */
void logError(const char* functionName, int errorNumber);

/**
 * Koi: releases the resampler, which may be NULL.
 */
void releaseResampler(Resampler* resampler);

/**
 * Koi: returns the resampler of the context, set up for the frame, or NULL in the case of an error.
 */
Resampler* getResampler(AVCodecContext* context, const AVFrame* frame);

/**
 * Releases the specified context.
 */
void releaseContext(AVCodecContext* context);

jstring ffmpegGetVersion(JNIEnv* env, jobject thiz) {
  return env->NewStringUTF(LIBAVCODEC_IDENT);
}

jint ffmpegGetInputBufferPaddingSize(JNIEnv* env, jobject thiz) {
  return (jint)AV_INPUT_BUFFER_PADDING_SIZE;
}

jboolean ffmpegHasDecoder(JNIEnv* env, jobject thiz, jstring codecName) {
  return getCodecByName(env, codecName) != NULL;
}

jlong ffmpegInitialize(JNIEnv* env, jobject thiz, jstring codecName,
                       jbyteArray extraData, jboolean outputFloat,
                       jint rawSampleRate, jint rawChannelCount) {
  const AVCodec* codec = getCodecByName(env, codecName);
  if (!codec) {
    LOGE("Codec not found.");
    return 0L;
  }
  return (jlong)createContext(env, codec, extraData, outputFloat, rawSampleRate,
                              rawChannelCount);
}

jint ffmpegDecode(JNIEnv* env, jobject thiz, jlong context, jobject inputData,
                  jint inputSize, jobject decoderOutputBuffer,
                  jobject outputData, jint outputSize) {
  if (!context) {
    LOGE("Context must be non-NULL.");
    return -1;
  }
  if (!inputData || !decoderOutputBuffer || !outputData) {
    LOGE("Input and output buffers must be non-NULL.");
    return -1;
  }
  if (inputSize < 0) {
    LOGE("Invalid input buffer size: %d.", inputSize);
    return -1;
  }
  if (outputSize < 0) {
    LOGE("Invalid output buffer length: %d", outputSize);
    return -1;
  }
  uint8_t* inputBuffer = (uint8_t*)env->GetDirectBufferAddress(inputData);
  uint8_t* outputBuffer = (uint8_t*)env->GetDirectBufferAddress(outputData);
  AVPacket* packet = av_packet_alloc();
  if (!packet) {
    LOGE("Failed to allocate packet.");
    return -1;
  }
  packet->data = inputBuffer;
  packet->size = inputSize;
  const int ret =
      decodePacket((AVCodecContext*)context, packet, outputBuffer, outputSize,
                   GrowOutputBufferCallback{env, thiz, decoderOutputBuffer});
  av_packet_free(&packet);
  return ret;
}

uint8_t* GrowOutputBufferCallback::operator()(int requiredSize) const {
  jobject newOutputData = env->CallObjectMethod(
      thiz, growOutputBufferMethod, decoderOutputBuffer, requiredSize);
  if (env->ExceptionCheck()) {
    LOGE("growOutputBuffer() failed");
    env->ExceptionDescribe();
    return nullptr;
  }
  return static_cast<uint8_t*>(env->GetDirectBufferAddress(newOutputData));
}

jint ffmpegGetChannelCount(JNIEnv* env, jobject thiz, jlong context) {
  if (!context) {
    LOGE("Context must be non-NULL.");
    return -1;
  }
  const Resampler* resampler =
      static_cast<Resampler*>(((AVCodecContext*)context)->opaque);
  if (resampler) return resampler->outLayout.nb_channels;
  return ((AVCodecContext*)context)->ch_layout.nb_channels;
}

jint ffmpegGetSampleRate(JNIEnv* env, jobject thiz, jlong context) {
  if (!context) {
    LOGE("Context must be non-NULL.");
    return -1;
  }
  const Resampler* resampler =
      static_cast<Resampler*>(((AVCodecContext*)context)->opaque);
  if (resampler) return resampler->outRate;
  return ((AVCodecContext*)context)->sample_rate;
}

jlong ffmpegReset(JNIEnv* env, jobject thiz, jlong jContext,
                  jbyteArray extraData) {
  AVCodecContext* context = (AVCodecContext*)jContext;
  if (!context) {
    LOGE("Tried to reset without a context.");
    return 0L;
  }

  AVCodecID codecId = context->codec_id;
  if (codecId == AV_CODEC_ID_TRUEHD) {
    jboolean outputFloat =
        (jboolean)(context->request_sample_fmt == OUTPUT_FORMAT_PCM_FLOAT);
    // Release and recreate the context if the codec is TrueHD.
    // TODO: Figure out why flushing doesn't work for this codec.
    // Koi: keep the resampler, FfmpegAudioDecoder doesn't read the output format again.
    void* resampler = context->opaque;
    context->opaque = NULL;
    releaseContext(context);
    const AVCodec* codec = avcodec_find_decoder(codecId);
    if (!codec) {
      LOGE("Unexpected error finding codec %d.", codecId);
      releaseResampler(static_cast<Resampler*>(resampler));
      return 0L;
    }
    context = createContext(env, codec, extraData, outputFloat,
                            /* rawSampleRate= */ -1,
                            /* rawChannelCount= */ -1);
    if (context) {
      context->opaque = resampler;
    } else {
      releaseResampler(static_cast<Resampler*>(resampler));
    }
    return (jlong)context;
  }

  avcodec_flush_buffers(context);
  return (jlong)context;
}

void ffmpegRelease(JNIEnv* env, jobject thiz, jlong context) {
  if (context) {
    releaseContext((AVCodecContext*)context);
  }
}

const AVCodec* getCodecByName(JNIEnv* env, jstring codecName) {
  if (!codecName) {
    return NULL;
  }
  const char* codecNameChars = env->GetStringUTFChars(codecName, NULL);
  const AVCodec* codec = avcodec_find_decoder_by_name(codecNameChars);
  env->ReleaseStringUTFChars(codecName, codecNameChars);
  return codec;
}

AVCodecContext* createContext(JNIEnv* env, const AVCodec* codec,
                              jbyteArray extraData, jboolean outputFloat,
                              jint rawSampleRate, jint rawChannelCount) {
  AVCodecContext* context = avcodec_alloc_context3(codec);
  if (!context) {
    LOGE("Failed to allocate context.");
    return NULL;
  }
  context->request_sample_fmt =
      outputFloat ? OUTPUT_FORMAT_PCM_FLOAT : OUTPUT_FORMAT_PCM_16BIT;
  if (extraData) {
    jsize size = env->GetArrayLength(extraData);
    context->extradata_size = size;
    context->extradata =
        (uint8_t*)av_malloc(size + AV_INPUT_BUFFER_PADDING_SIZE);
    if (!context->extradata) {
      LOGE("Failed to allocate extradata.");
      releaseContext(context);
      return NULL;
    }
    env->GetByteArrayRegion(extraData, 0, size, (jbyte*)context->extradata);
  }
  if (context->codec_id == AV_CODEC_ID_PCM_MULAW ||
      context->codec_id == AV_CODEC_ID_PCM_ALAW) {
    context->sample_rate = rawSampleRate;
    av_channel_layout_default(&context->ch_layout, rawChannelCount);
  }
  context->err_recognition = AV_EF_IGNORE_ERR;
  int result = avcodec_open2(context, codec, NULL);
  if (result < 0) {
    logError("avcodec_open2", result);
    releaseContext(context);
    return NULL;
  }
  return context;
}

int decodePacket(AVCodecContext* context, AVPacket* packet,
                 uint8_t* outputBuffer, int outputSize,
                 GrowOutputBufferCallback growBuffer) {
  int result = 0;
  // Queue input data.
  result = avcodec_send_packet(context, packet);
  if (result) {
    logError("avcodec_send_packet", result);
    return transformError(result);
  }

  // Dequeue output data until it runs out.
  int outSize = 0;
  while (true) {
    AVFrame* frame = av_frame_alloc();
    if (!frame) {
      LOGE("Failed to allocate output frame.");
      return AUDIO_DECODER_ERROR_INVALID_DATA;
    }
    result = avcodec_receive_frame(context, frame);
    if (result) {
      av_frame_free(&frame);
      if (result == AVERROR(EAGAIN)) {
        break;
      }
      logError("avcodec_receive_frame", result);
      return transformError(result);
    }

    // Resample output.
    Resampler* resampler = getResampler(context, frame);
    if (!resampler) {
      av_frame_free(&frame);
      return AUDIO_DECODER_ERROR_INVALID_DATA;
    }
    SwrContext* resampleContext = resampler->swr;
    int bytesPerSample = av_get_bytes_per_sample(context->request_sample_fmt) *
                         resampler->outLayout.nb_channels;
    int outSamples = swr_get_out_samples(resampleContext, frame->nb_samples);
    if (outSamples < 0) {
      logError("swr_get_out_samples", outSamples);
      av_frame_free(&frame);
      return AUDIO_DECODER_ERROR_INVALID_DATA;
    }
    int bufferOutSize = bytesPerSample * outSamples;
    if (outSize + bufferOutSize > outputSize) {
      LOGD(
          "Output buffer size (%d) too small for output data (%d), "
          "reallocating buffer.",
          outputSize, outSize + bufferOutSize);
      outputSize = outSize + bufferOutSize;
      outputBuffer = growBuffer(outputSize);
      if (!outputBuffer) {
        LOGE("Failed to reallocate output buffer.");
        av_frame_free(&frame);
        return AUDIO_DECODER_ERROR_OTHER;
      }
      // Koi: the new buffer already holds the samples of the earlier frames.
      outputBuffer += outSize;
    }
    // Koi: the capacity is in samples per channel, not in bytes.
    result = swr_convert(resampleContext, &outputBuffer, outSamples,
                         (const uint8_t**)frame->extended_data,
                         frame->nb_samples);
    av_frame_free(&frame);
    if (result < 0) {
      logError("swr_convert", result);
      return AUDIO_DECODER_ERROR_INVALID_DATA;
    }
    // Koi: when the sample rate changed, the resampler keeps a few samples for the next frame.
    if (resampler->inRate == resampler->outRate) {
      int available = swr_get_out_samples(resampleContext, 0);
      if (available != 0) {
        LOGE("Expected no samples remaining after resampling, but found %d.",
             available);
        return AUDIO_DECODER_ERROR_INVALID_DATA;
      }
    }
    outputBuffer += bytesPerSample * result;
    outSize += bytesPerSample * result;
  }
  return outSize;
}

/** Copies the layout; one that only states the number of channels becomes the usual one for that number. */
static int copyLayout(AVChannelLayout* to, const AVChannelLayout* from) {
  if (from->order != AV_CHANNEL_ORDER_UNSPEC) {
    return av_channel_layout_copy(to, from);
  }
  int channels = from->nb_channels;
  av_channel_layout_uninit(to);
  av_channel_layout_default(to, channels);
  return 0;
}

Resampler* getResampler(AVCodecContext* context, const AVFrame* frame) {
  AVChannelLayout layout = {};
  int result = copyLayout(&layout, &frame->ch_layout);
  if (result < 0 || layout.nb_channels <= 0 || frame->sample_rate <= 0) {
    LOGE("Unusable frame: %d channels, %d Hz.", layout.nb_channels,
         frame->sample_rate);
    av_channel_layout_uninit(&layout);
    return NULL;
  }
  Resampler* resampler = static_cast<Resampler*>(context->opaque);
  if (!resampler) {
    resampler = static_cast<Resampler*>(av_mallocz(sizeof(Resampler)));
    if (!resampler || copyLayout(&resampler->outLayout, &layout) < 0) {
      LOGE("Failed to allocate resampler.");
      av_free(resampler);
      av_channel_layout_uninit(&layout);
      return NULL;
    }
    resampler->outRate = frame->sample_rate;
    context->opaque = resampler;
  }
  if (resampler->swr && resampler->inFormat == frame->format &&
      resampler->inRate == frame->sample_rate &&
      av_channel_layout_compare(&resampler->inLayout, &layout) == 0) {
    av_channel_layout_uninit(&layout);
    return resampler;
  }

  if (resampler->swr) {
    LOGD("Audio changed to %d channels, %d Hz.", layout.nb_channels,
         frame->sample_rate);
  }
  swr_free(&resampler->swr);
  result = swr_alloc_set_opts2(
      &resampler->swr, &resampler->outLayout, context->request_sample_fmt,
      resampler->outRate, &layout, static_cast<AVSampleFormat>(frame->format),
      frame->sample_rate, /* log_offset= */ 0, /* log_ctx= */ NULL);
  if (result >= 0) result = swr_init(resampler->swr);
  if (result < 0) {
    logError("swr_init", result);
    swr_free(&resampler->swr);
    av_channel_layout_uninit(&layout);
    return NULL;
  }
  av_channel_layout_uninit(&resampler->inLayout);
  resampler->inLayout = layout;
  resampler->inFormat = frame->format;
  resampler->inRate = frame->sample_rate;
  return resampler;
}

void releaseResampler(Resampler* resampler) {
  if (!resampler) {
    return;
  }
  swr_free(&resampler->swr);
  av_channel_layout_uninit(&resampler->inLayout);
  av_channel_layout_uninit(&resampler->outLayout);
  av_free(resampler);
}

int transformError(int errorNumber) {
  return errorNumber == AVERROR_INVALIDDATA ? AUDIO_DECODER_ERROR_INVALID_DATA
                                            : AUDIO_DECODER_ERROR_OTHER;
}

void logError(const char* functionName, int errorNumber) {
  char* buffer = (char*)malloc(ERROR_STRING_BUFFER_LENGTH * sizeof(char));
  av_strerror(errorNumber, buffer, ERROR_STRING_BUFFER_LENGTH);
  LOGE("Error in %s: %s", functionName, buffer);
  free(buffer);
}

void releaseContext(AVCodecContext* context) {
  if (!context) {
    return;
  }
  releaseResampler(static_cast<Resampler*>(context->opaque));
  context->opaque = NULL;
  avcodec_free_context(&context);
}

jint JNI_OnLoad(JavaVM* vm, void* reserved) {
  JNIEnv* env;
  if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
    LOGE("JNI_OnLoad: GetEnv failed");
    return -1;
  }
  jclass clazz =
      env->FindClass("androidx/media3/decoder/ffmpeg/FfmpegAudioDecoder");
  if (!clazz) {
    LOGE("JNI_OnLoad: FindClass failed");
    return -1;
  }
  growOutputBufferMethod =
      env->GetMethodID(clazz, "growOutputBuffer",
                       "(Landroidx/media3/decoder/"
                       "SimpleDecoderOutputBuffer;I)Ljava/nio/ByteBuffer;");
  if (!growOutputBufferMethod) {
    LOGE("JNI_OnLoad: GetMethodID failed");
    return -1;
  }
  static const JNINativeMethod kFfmpegAudioDecoderMethods[] = {
      {"ffmpegInitialize", "(Ljava/lang/String;[BZII)J",
       reinterpret_cast<void*>(ffmpegInitialize)},
      {"ffmpegDecode",
       "(JLjava/nio/ByteBuffer;ILandroidx/media3/decoder/"
       "SimpleDecoderOutputBuffer;Ljava/nio/ByteBuffer;I)I",
       reinterpret_cast<void*>(ffmpegDecode)},
      {"ffmpegGetChannelCount", "(J)I",
       reinterpret_cast<void*>(ffmpegGetChannelCount)},
      {"ffmpegGetSampleRate", "(J)I",
       reinterpret_cast<void*>(ffmpegGetSampleRate)},
      {"ffmpegReset", "(J[B)J", reinterpret_cast<void*>(ffmpegReset)},
      {"ffmpegRelease", "(J)V", reinterpret_cast<void*>(ffmpegRelease)},
  };
  if (env->RegisterNatives(clazz, kFfmpegAudioDecoderMethods,
                           sizeof(kFfmpegAudioDecoderMethods) /
                               sizeof(kFfmpegAudioDecoderMethods[0])) < 0) {
    LOGE("JNI_OnLoad: RegisterNatives failed for FfmpegAudioDecoder");
    return -1;
  }

  jclass libraryClazz =
      env->FindClass("androidx/media3/decoder/ffmpeg/FfmpegLibrary");
  if (!libraryClazz) {
    LOGE("JNI_OnLoad: FindClass failed for FfmpegLibrary");
    return -1;
  }
  static const JNINativeMethod kFfmpegLibraryMethods[] = {
      {"ffmpegGetVersion", "()Ljava/lang/String;",
       reinterpret_cast<void*>(ffmpegGetVersion)},
      {"ffmpegGetInputBufferPaddingSize", "()I",
       reinterpret_cast<void*>(ffmpegGetInputBufferPaddingSize)},
      {"ffmpegHasDecoder", "(Ljava/lang/String;)Z",
       reinterpret_cast<void*>(ffmpegHasDecoder)},
  };
  if (env->RegisterNatives(libraryClazz, kFfmpegLibraryMethods,
                           sizeof(kFfmpegLibraryMethods) /
                               sizeof(kFfmpegLibraryMethods[0])) < 0) {
    LOGE("JNI_OnLoad: RegisterNatives failed for FfmpegLibrary");
    return -1;
  }

  return JNI_VERSION_1_6;
}
