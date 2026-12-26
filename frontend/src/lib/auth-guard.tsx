import { useEffect, useState } from "react";
import { Outlet, useNavigate } from "react-router-dom";
import { me } from "./api";

export function ProtectedRoute() {
  const navigate = useNavigate();
  const [status, setStatus] = useState<"loading" | "authenticated" | "unauthenticated">(
    "loading"
  );

  useEffect(() => {
    let cancelled = false;
    me()
      .then((res) => {
        if (!cancelled) {
          setStatus(res.ok ? "authenticated" : "unauthenticated");
        }
      })
      .catch(() => {
        if (!cancelled) {
          setStatus("unauthenticated");
        }
      });
    return () => {
      cancelled = true;
    };
  }, []);

  if (status === "loading") {
    return null;
  }
  if (status === "unauthenticated") {
    navigate("/login");
    return null;
  }
  return <Outlet />;
}
