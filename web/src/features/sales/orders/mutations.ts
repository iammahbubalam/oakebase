import { useMutation, useQueryClient } from "@tanstack/react-query";
import { api } from "@/data/api/browser";
import type { components } from "@/generated/schema";

export function useCreateSalesOrder(organizationId: string) {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: async (body: components["schemas"]["CreateSalesOrderRequest"]) => {
      const response = await api.POST("/api/v1/sales-orders", {
        params: { header: { "Idempotency-Key": crypto.randomUUID() } },
        body,
      });
      return response.data;
    },
    onSuccess: () => {
      // Invalidate the sales orders list to refetch
      queryClient.invalidateQueries({ queryKey: ["sales", "orders", "list", organizationId] });
      // Optionally, we could also update the detail if we know the ID
    },
  });
}

export function useConfirmSalesOrder(organizationId: string, salesOrderId: string) {
  return useMutation({
    mutationFn: async () => {
      const response = await api.POST("/api/v1/sales-orders/{id}/confirm", {
        params: {
          path: { id: salesOrderId },
          header: { "Idempotency-Key": crypto.randomUUID() },
        },
      });
      return response.data;
    },
  });
}

export function useCancelSalesOrder(organizationId: string, salesOrderId: string) {
  return useMutation({
    mutationFn: async () => {
      const response = await api.POST("/api/v1/sales-orders/{id}/cancel", {
        params: {
          path: { id: salesOrderId },
          header: { "Idempotency-Key": crypto.randomUUID() },
        },
      });
      return response.data;
    },
  });
}

export function useCloseSalesOrder(organizationId: string, salesOrderId: string) {
  return useMutation({
    mutationFn: async () => {
      const response = await api.POST("/api/v1/sales-orders/{id}/close", {
        params: {
          path: { id: salesOrderId },
          header: { "Idempotency-Key": crypto.randomUUID() },
        },
      });
      return response.data;
    },
  });
}
