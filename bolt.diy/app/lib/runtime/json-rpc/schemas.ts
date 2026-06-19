import { z } from 'zod';
import { JSON_RPC_VERSION } from './protocol';

export const JsonRpcIdSchema = z.union([z.string(), z.number().int()]);

const JsonRpcBaseSchema = z.object({
  jsonrpc: z.literal(JSON_RPC_VERSION),
});

export const JsonRpcRequestSchema = JsonRpcBaseSchema.extend({
  id: JsonRpcIdSchema,
  method: z.string().min(1),
  params: z.unknown().optional(),
});

export const JsonRpcNotificationSchema = JsonRpcBaseSchema.extend({
  method: z.string().min(1),
  params: z.unknown().optional(),
}).refine((value) => !('id' in value), {
  message: 'notification must not contain id',
});

export const JsonRpcSuccessResponseSchema = JsonRpcBaseSchema.extend({
  id: JsonRpcIdSchema.nullable(),
  result: z.unknown(),
}).refine((value) => !('error' in value), {
  message: 'success response must not contain error',
});

export const JsonRpcErrorResponseSchema = JsonRpcBaseSchema.extend({
  id: JsonRpcIdSchema.nullable(),
  error: z.object({
    code: z.number().int(),
    message: z.string().min(1),
    data: z.unknown().optional(),
  }),
}).refine((value) => !('result' in value), {
  message: 'error response must not contain result',
});
